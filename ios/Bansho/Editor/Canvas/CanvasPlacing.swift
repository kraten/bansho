import BanshoModel
import PhotosUI
import UIKit
import UniformTypeIdentifiers

extension EditorCanvasView: PHPickerViewControllerDelegate {
    /// A sticker is never placed larger than this share of the page it goes on.
    static let stickerPageShare: Float = 0.9
    /// A picture arrives at most this share of the page across, or down.
    static let picturePageShare: Float = 0.6

    /// Where something new goes: the middle of what is on screen between the
    /// bars and the tray, on the page there or the page in view.
    func placeAt() -> (index: Int, x: Float, y: Float)? {
        let middle = CGPoint(x: bounds.width / 2, y: (surface.topInset + bounds.height - surface.bottomReserve) / 2)
        let index = pageIndex(at: middle) ?? (editor.pageFlow == .horizontal ? turnedPage : surface.pageInView)
        guard session.pages.indices.contains(index) else { return nil }
        let (x, y) = pagePoint(middle, page: index)
        return (index, x, y)
    }

    /// Puts a new thing on a page as one undo step, and selects it, so it can be moved and sized at once.
    private func place(_ element: PageElement, on index: Int) {
        let page = session.pages[index]
        edit(page.id, removed: [], added: [element])
        select(index, [element])
    }

    /// Puts a sticker in the middle of what is on screen and selects it. `tint`
    /// is the colour line art (an arrow) is drawn in; a sticker that is a picture takes none.
    func placeStickerNow(_ key: String, tint: UInt32) {
        commitText()
        clearSelection()
        let shelf = StickerShelf.shared
        let colour = shelf.isTintable(key) ? tint : StickerElement.noTint
        guard let art = shelf.art(key, tint: colour), let (index, x, y) = placeAt() else { return }
        let size = session.pages[index].size
        let wanted = shelf.placedSize(key, art: art)
        let boxWidth = Float(wanted.width)
        let boxHeight = Float(wanted.height)
        guard boxWidth > 0, boxHeight > 0 else { return }
        let fit = min(1, min(size.width * Self.stickerPageShare / boxWidth, size.height * Self.stickerPageShare / boxHeight))
        let width = (boxWidth * fit).clamped(StickerElement.minSide, StickerElement.maxSide)
        let height = (boxHeight * fit).clamped(StickerElement.minSide, StickerElement.maxSide)
        let left = (x - width / 2).clamped(0, max(0, size.width - width))
        let top = (y - height / 2).clamped(0, max(0, size.height - height))
        let sticker = StickerElement(
            id: Ids.next(), pageId: session.pages[index].id, z: session.nextZ(), sticker: key,
            width: width, height: height, transform: Affine.translation(left, top), tint: colour
        )
        place(.sticker(sticker), on: index)
    }

    // MARK: Pictures

    /// Opens the system's picker: no permission is asked for, and only the picture chosen is shared.
    func pickPicture() {
        commitText()
        var configuration = PHPickerConfiguration()
        configuration.filter = .images
        configuration.selectionLimit = 1
        let picker = PHPickerViewController(configuration: configuration)
        picker.delegate = self
        presenter()?.present(picker, animated: true)
    }

    private func presenter() -> UIViewController? {
        var top = window?.rootViewController
        while let shown = top?.presentedViewController { top = shown }
        return top
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let provider = results.first?.itemProvider else { return }
        let type = provider.registeredTypeIdentifiers.first { UTType($0)?.conforms(to: .image) == true } ?? UTType.image.identifier
        provider.loadDataRepresentation(forTypeIdentifier: type) { [weak self] data, _ in
            Task { @MainActor in self?.pictureArrived(data) }
        }
    }

    /// Brings in a picture the user picked, as Android's `PictureImporter`:
    /// size-capped, read only far enough to know it is a picture and its
    /// shape, kept with the notebook, and placed.
    func pictureArrived(_ data: Data?) {
        guard let data else {
            editor.pictureFailure = S.pictureUnreadable
            return
        }
        if data.count > CanvasPictures.maxBytes {
            editor.pictureFailure = S.pictureTooLarge
            return
        }
        guard let measured = CanvasPictures.measure(data) else {
            editor.pictureFailure = S.pictureNotPicture
            return
        }
        guard let hash = session.storage.storeFile(data, mime: UTType(filenameExtension: measured.ext)?.preferredMIMEType) else {
            editor.pictureFailure = S.pictureUnreadable
            return
        }
        pictures.retry(hash)
        placePicture(hash, pixelWidth: measured.width, pixelHeight: measured.height)
    }

    /// Puts a picture in the middle of what is on screen, at most a little over
    /// half the page across, and selects it. One undo step.
    func placePicture(_ hash: String, pixelWidth: Int, pixelHeight: Int) {
        guard pixelWidth > 0, pixelHeight > 0 else { return }
        commitText()
        clearSelection()
        guard let (index, x, y) = placeAt() else { return }
        let size = session.pages[index].size
        let fit = min(size.width * Self.picturePageShare / Float(pixelWidth), size.height * Self.picturePageShare / Float(pixelHeight))
        let width = (Float(pixelWidth) * fit).clamped(ImageElement.minSide, ImageElement.maxSide)
        let height = (Float(pixelHeight) * fit).clamped(ImageElement.minSide, ImageElement.maxSide)
        let left = (x - width / 2).clamped(0, max(0, size.width - width))
        let top = (y - height / 2).clamped(0, max(0, size.height - height))
        let picture = ImageElement(
            id: Ids.next(), pageId: session.pages[index].id, z: session.nextZ(), blob: hash,
            width: width, height: height, transform: Affine.translation(left, top)
        )
        place(.image(picture), on: index)
    }

    // MARK: Web addresses and tables

    /// Makes what a web address shows on the page. Without a preview nothing
    /// goes online: the link is the address itself. With one, the page (or for
    /// YouTube, the video's own description) is fetched once, now, and its
    /// picture kept with the notebook.
    func addWebNow(_ url: String, preview: Bool) {
        if !preview, Links.youTubeId(url) == nil {
            placeWeb(WebPreviews.Preview(kind: .link, url: url, title: "", description: "", site: Links.site(url)))
            return
        }
        if editor.fetchingPreview { return }
        editor.fetchingPreview = true
        Task { @MainActor [weak self] in
            let found = await WebPreviews.preview(url)
            guard let self else { return }
            self.editor.fetchingPreview = false
            self.placeWeb(found)
        }
    }

    /// Puts a web card in the middle of what is on screen and selects it. One undo step.
    func placeWeb(_ found: WebPreviews.Preview) {
        commitText()
        clearSelection()
        guard let (index, x, y) = placeAt() else { return }
        var image: String?
        if let bytes = found.image, CanvasPictures.measure(bytes) != nil {
            image = session.storage.storeFile(bytes, mime: found.imageType)
            if let image { pictures.retry(image) }
        }
        let size = session.pages[index].size
        let (w, h) = WebCards.defaultSize(found.kind, title: found.title.isEmpty ? found.url : found.title)
        let fit = min(1, (size.width - Self.textMargin * 2) / w)
        let width = w * fit
        let height = h * fit
        let left = (x - width / 2).clamped(0, max(0, size.width - width))
        let top = (y - height / 2).clamped(0, max(0, size.height - height))
        let card = WebElement(
            id: Ids.next(), pageId: session.pages[index].id, z: session.nextZ(), kind: found.kind, url: found.url,
            title: found.title, description: found.description, site: found.site, image: image,
            width: width, height: height, transform: Affine.translation(left, top)
        )
        place(.web(card), on: index)
    }

    /// Puts an empty table of `rows` by `columns` in the middle of what is on screen, selected. One undo step.
    func placeTable(rows: Int, columns: Int) {
        commitText()
        clearSelection()
        guard rows > 0, columns > 0, let (index, x, y) = placeAt() else { return }
        let page = session.pages[index]
        let text = editor.tools.text
        var table = TableElement.blank(id: Ids.next(), pageId: page.id, z: session.nextZ(), rows: rows, columns: columns, fontSize: text.size, color: text.color, transform: .identity)
        // Wider than the page allows, the columns narrow to fit.
        let room = page.size.width - Self.textMargin * 2
        if table.width > room {
            let narrow = max(room / Float(columns), TableElement.minColumn)
            table.columnWidths = [Float](repeating: narrow, count: columns)
        }
        let left = (x - table.width / 2).clamped(0, max(0, page.size.width - table.width))
        let top = (y - table.height / 2).clamped(0, max(0, page.size.height - table.height))
        table.transform = Affine.translation(left, top)
        place(.table(table), on: index)
    }

    // MARK: Following links

    /// Goes where a link leads: a page of this notebook is scrolled to; a web
    /// address opens in the browser (a YouTube video in the YouTube app, where
    /// it is installed). A page that has since been deleted is said so.
    func followLink(_ link: String) {
        if let page = Links.pageOf(link) {
            if let index = session.indexOf(page) {
                showPage(index)
            } else {
                show(note: S.linkGone)
            }
            return
        }
        guard Links.isWeb(link), let url = URL(string: link) else { return }
        UIApplication.shared.open(url)
    }
}
