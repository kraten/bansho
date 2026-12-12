/// The eraser on a picture: where it passes, the picture is cleared. What it
/// clears is kept with the picture as ``Erasure``s, in the picture's own box,
/// so the file itself is never changed. One rub of the eraser is one erasure,
/// however many frames it is gathered over: a run that carries on from where
/// the last erasure ended extends it. The same as Android's `PictureEraser`.
public enum PictureEraser {
    /// `picture` with the run of `sweeps` (page points) cleared from it, or
    /// nil when the run never reached it. Erasing past the most a picture
    /// keeps (``ImageElement/maxErasedPoints``) is left out.
    public static func erase(_ picture: ImageElement, _ sweeps: [Eraser.Sweep]) -> ImageElement? {
        guard let inverse = picture.transform.inverse() else { return nil }
        let local = picture.transform.isIdentity ? sweeps : sweeps.map { $0.toLocal(inverse) }
        var erased = picture.erased
        var total = erased.reduce(0) { $0 + $1.pointCount }
        var touched = false
        var run: [Float] = []
        var radius: Float = 0

        func keep() {
            if run.isEmpty { return }
            let points = run
            run = []
            // Carrying on from where the last erasure stopped: the same rub, gathered over another frame.
            if let last = erased.last, last.radius == radius,
               last.points[last.points.count - 2] == points[0], last.points[last.points.count - 1] == points[1] {
                let added = points.count / 2 - 1
                if added <= 0 || total + added > ImageElement.maxErasedPoints { return }
                erased[erased.count - 1] = Erasure(points: last.points + points[2...], radius: radius)
                total += added
            } else {
                if total + points.count / 2 > ImageElement.maxErasedPoints { return }
                erased.append(Erasure(points: points, radius: radius))
                total += points.count / 2
            }
        }

        for sweep in local {
            if !reaches(sweep, picture.width, picture.height) {
                keep()
                continue
            }
            touched = true
            let follows = run.count >= 2 && radius == sweep.radius && run[run.count - 2] == sweep.x0 && run[run.count - 1] == sweep.y0
            if !follows {
                keep()
                radius = sweep.radius
                run += [sweep.x0, sweep.y0]
            }
            if sweep.x1 != sweep.x0 || sweep.y1 != sweep.y0 { run += [sweep.x1, sweep.y1] }
        }
        keep()
        guard touched else { return nil }
        var out = picture
        out.erased = erased
        return out
    }

    /// True when the sweep's capsule reaches into the box from (0, 0) to (`width`, `height`).
    private static func reaches(_ sweep: Eraser.Sweep, _ width: Float, _ height: Float) -> Bool {
        let left = kmin(sweep.x0, sweep.x1) - sweep.radius
        let right = kmax(sweep.x0, sweep.x1) + sweep.radius
        let top = kmin(sweep.y0, sweep.y1) - sweep.radius
        let bottom = kmax(sweep.y0, sweep.y1) + sweep.radius
        return right >= 0 && left <= width && bottom >= 0 && top <= height
    }
}
