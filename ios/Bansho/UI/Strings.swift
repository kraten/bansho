// Written by tools/make_ios_strings.py from the Android app's strings.xml. Do not edit by hand:
// change the Android string and run the script again.

import Foundation

/// Every string the app shows, the same words as on Android, looked up by Android's names.
enum S {
    static var appName: String { String(localized: "app_name", defaultValue: "Bansho") }
    static var actionCancel: String { String(localized: "action_cancel", defaultValue: "Cancel") }
    static var actionCreate: String { String(localized: "action_create", defaultValue: "Create") }
    static var actionSave: String { String(localized: "action_save", defaultValue: "Save") }
    static var actionClose: String { String(localized: "action_close", defaultValue: "Close") }
    static var actionNotNow: String { String(localized: "action_not_now", defaultValue: "Not now") }
    static var actionDone: String { String(localized: "action_done", defaultValue: "Done") }
    static var untitled: String { String(localized: "untitled", defaultValue: "Untitled") }
    static var libraryGreetingMorning: String { String(localized: "library_greeting_morning", defaultValue: "Good morning") }
    static var libraryGreetingAfternoon: String { String(localized: "library_greeting_afternoon", defaultValue: "Good afternoon") }
    static var libraryGreetingEvening: String { String(localized: "library_greeting_evening", defaultValue: "Good evening") }
    static var libraryGreetingSub: String { String(localized: "library_greeting_sub", defaultValue: "What will you write today?") }
    static var libraryHome: String { String(localized: "library_home", defaultValue: "All notebooks") }
    static var librarySearchOpen: String { String(localized: "library_search_open", defaultValue: "Search") }
    static var librarySearchClose: String { String(localized: "library_search_close", defaultValue: "Close search") }
    static var libraryTabNotebooks: String { String(localized: "library_tab_notebooks", defaultValue: "All") }
    static var libraryTabFavourites: String { String(localized: "library_tab_favourites", defaultValue: "Favourites") }
    static var libraryTabTrash: String { String(localized: "library_tab_trash", defaultValue: "Trash") }
    static var librarySearchHint: String { String(localized: "library_search_hint", defaultValue: "Search notebooks") }
    static var libraryNewNotebook: String { String(localized: "library_new_notebook", defaultValue: "New notebook") }
    static var libraryCreate: String { String(localized: "library_create", defaultValue: "Create") }
    static var libraryImportPdf: String { String(localized: "library_import_pdf", defaultValue: "Import a PDF") }
    static var libraryNewFolder: String { String(localized: "library_new_folder", defaultValue: "New folder") }
    static var libraryEmptyFirst: String { String(localized: "library_empty_first", defaultValue: "No notebooks yet. Start one, or bring in a PDF to write on.") }
    static var syncContinueWithGoogle: String { String(localized: "sync_continue_with_google", defaultValue: "Continue with Google") }
    static var syncOfferBringTitle: String { String(localized: "sync_offer_bring_title", defaultValue: "Already use Bansho?") }
    static var syncOfferBringBody: String { String(localized: "sync_offer_bring_body", defaultValue: "Connect Google Drive and your notebooks come over to this device.") }
    static var syncOfferKeepTitle: String { String(localized: "sync_offer_keep_title", defaultValue: "Your notebooks, everywhere") }
    static var syncOfferKeepBody: String { String(localized: "sync_offer_keep_body", defaultValue: "Kept in your own Google Drive, where only you can read them.") }
    static var libraryEmptyFavourites: String { String(localized: "library_empty_favourites", defaultValue: "No favourites yet. Mark a notebook from its menu.") }
    static var libraryEmptyTrash: String { String(localized: "library_empty_trash", defaultValue: "The trash is empty.") }
    static var libraryEmptySearch: String { String(localized: "library_empty_search", defaultValue: "No notebook is called that.") }
    static var libraryEmptyFolder: String { String(localized: "library_empty_folder", defaultValue: "This folder is empty.") }
    static var libraryTrashNote: String { String(localized: "library_trash_note", defaultValue: "Notebooks in the trash are deleted for good after 30 days.") }
    static var libraryEmptyTrashAction: String { String(localized: "library_empty_trash_action", defaultValue: "Empty trash") }
    static var librarySort: String { String(localized: "library_sort", defaultValue: "Sort") }
    static var librarySortRecent: String { String(localized: "library_sort_recent", defaultValue: "Last edited") }
    static var librarySortName: String { String(localized: "library_sort_name", defaultValue: "Name") }
    static var librarySortCreated: String { String(localized: "library_sort_created", defaultValue: "Date created") }
    static var libraryOptions: String { String(localized: "library_options", defaultValue: "Library options") }
    static var libraryLicences: String { String(localized: "library_licences", defaultValue: "Open-source licences") }
    static var syncMenu: String { String(localized: "sync_menu", defaultValue: "Sync") }
    static var syncTitleNew: String { String(localized: "sync_title_new", defaultValue: "Sync with Google Drive") }
    static var syncTitle: String { String(localized: "sync_title", defaultValue: "Sync") }
    static var syncAbout: String { String(localized: "sync_about", defaultValue: "Your notebooks and pens, the same on every device. Bansho keeps them in a hidden folder in your own Google Drive.") }
    static var syncHint: String { String(localized: "sync_hint", defaultValue: "Pictures and PDFs count toward your Google storage.") }
    static var syncConnect: String { String(localized: "sync_connect", defaultValue: "Connect Google Drive") }
    static var syncConnecting: String { String(localized: "sync_connecting", defaultValue: "Connecting…") }
    static var syncSignIn: String { String(localized: "sync_sign_in", defaultValue: "Sign in again") }
    static var syncTryAgain: String { String(localized: "sync_try_again", defaultValue: "Try again") }
    static var syncSendNow: String { String(localized: "sync_send_now", defaultValue: "Send now") }
    static var syncDisconnect: String { String(localized: "sync_disconnect", defaultValue: "Disconnect") }
    static func syncUpToDate(_ a1: String) -> String { String(format: String(localized: "sync_up_to_date", defaultValue: "Synced %1$@"), a1) }
    static var syncJustNow: String { String(localized: "sync_just_now", defaultValue: "just now") }
    static var syncNotYet: String { String(localized: "sync_not_yet", defaultValue: "Waiting to sync") }
    static var syncWorking: String { String(localized: "sync_working", defaultValue: "Syncing…") }
    static func syncWaitingFiles(_ count: Int) -> String {
        count == 1 ? String(format: String(localized: "sync_waiting_files.one", defaultValue: "%ld picture or PDF waits for Wi-Fi"), count)
            : String(format: String(localized: "sync_waiting_files.other", defaultValue: "%ld pictures and PDFs wait for Wi-Fi"), count)
    }
    static var syncProblemSignIn: String { String(localized: "sync_problem_sign_in", defaultValue: "Sign in again to keep syncing") }
    static var syncProblemOffline: String { String(localized: "sync_problem_offline", defaultValue: "Offline. Syncs when you are back online") }
    static var syncProblemFull: String { String(localized: "sync_problem_full", defaultValue: "Your Google storage is full") }
    static var syncProblemUpdate: String { String(localized: "sync_problem_update", defaultValue: "Update Bansho to keep syncing") }
    static var syncProblemFailed: String { String(localized: "sync_problem_failed", defaultValue: "Last sync did not finish. Trying again soon") }
    static func syncMarkLabel(_ a1: String) -> String { String(format: String(localized: "sync_mark_label", defaultValue: "Sync: %1$@"), a1) }
    static var syncMarkOffline: String { String(localized: "sync_mark_offline", defaultValue: "Offline") }
    static var syncMarkSignIn: String { String(localized: "sync_mark_sign_in", defaultValue: "Sign in") }
    static var syncMarkFull: String { String(localized: "sync_mark_full", defaultValue: "Storage full") }
    static var syncMarkUpdate: String { String(localized: "sync_mark_update", defaultValue: "Update Bansho") }
    static var syncMarkFailed: String { String(localized: "sync_mark_failed", defaultValue: "Not synced") }
    static var syncFailureNoPlay: String { String(localized: "sync_failure_no_play", defaultValue: "Connecting Google Drive needs Google Play services, which this device does not have.") }
    static var syncFailureNotRegistered: String { String(localized: "sync_failure_not_registered", defaultValue: "Google does not know this copy of Bansho yet, so it cannot connect.") }
    static var syncFailureOffline: String { String(localized: "sync_failure_offline", defaultValue: "Bansho could not reach Google. Check your connection and try again.") }
    static var syncFailureRefused: String { String(localized: "sync_failure_refused", defaultValue: "Google did not allow the connection. Try again in a moment.") }
    static var syncStopTitle: String { String(localized: "sync_stop_title", defaultValue: "Stop syncing?") }
    static var syncStopBody: String { String(localized: "sync_stop_body", defaultValue: "Your notebooks stay on this device, and the copy in Google Drive stays for your other devices.") }
    static var linkedFolderMenu: String { String(localized: "linked_folder_menu", defaultValue: "Linked folder") }
    static var linkedFolderTitleNew: String { String(localized: "linked_folder_title_new", defaultValue: "Link a folder") }
    static var linkedFolderTitle: String { String(localized: "linked_folder_title", defaultValue: "Linked folder") }
    static var linkedFolderAbout: String { String(localized: "linked_folder_about", defaultValue: "Bansho keeps a copy of every notebook in a folder you choose, in an open format. Claude and other tools can read your notes there and add to them, and Bansho brings their changes in.") }
    static var linkedFolderHint: String { String(localized: "linked_folder_hint", defaultValue: "Pick a folder that a sync app, such as Syncthing, keeps in step with your computer.") }
    static var linkedFolderChoose: String { String(localized: "linked_folder_choose", defaultValue: "Choose folder") }
    static var linkedFolderChange: String { String(localized: "linked_folder_change", defaultValue: "Change folder") }
    static var linkedFolderStop: String { String(localized: "linked_folder_stop", defaultValue: "Stop linking") }
    static var linkedFolderUpToDate: String { String(localized: "linked_folder_up_to_date", defaultValue: "Up to date") }
    static var linkedFolderCopying: String { String(localized: "linked_folder_copying", defaultValue: "Copying your notebooks…") }
    static var linkedFolderBringingIn: String { String(localized: "linked_folder_bringing_in", defaultValue: "Bringing in changes…") }
    static var linkedFolderNoAccess: String { String(localized: "linked_folder_no_access", defaultValue: "Bansho can no longer write here. Choose the folder again.") }
    static var linkedFolderFailed: String { String(localized: "linked_folder_failed", defaultValue: "The last copy did not finish. Bansho tries again with your next change.") }
    static var linkedFolderHow: String { String(localized: "linked_folder_how", defaultValue: "Claude and other tools put their changes in the folder's inbox. Bansho brings them in while it is open, and they show on the page.") }
    static var trayInsert: String { String(localized: "tray_insert", defaultValue: "Links and videos") }
    static var trayTable: String { String(localized: "tray_table", defaultValue: "Table") }
    static var insertTitle: String { String(localized: "insert_title", defaultValue: "Add a link") }
    static var tableTitle: String { String(localized: "table_title", defaultValue: "Add a table") }
    static var insertWeb: String { String(localized: "insert_web", defaultValue: "Web address") }
    static var insertWebHint: String { String(localized: "insert_web_hint", defaultValue: "Paste a link or a YouTube address") }
    static var insertPaste: String { String(localized: "insert_paste", defaultValue: "Paste") }
    static var insertPreview: String { String(localized: "insert_preview", defaultValue: "Show a preview of the page") }
    static var insertVideoNote: String { String(localized: "insert_video_note", defaultValue: "A YouTube video: it shows its picture, and plays in the YouTube app when you press play.") }
    static var insertAddLink: String { String(localized: "insert_add_link", defaultValue: "Add link") }
    static var insertAddVideo: String { String(localized: "insert_add_video", defaultValue: "Add video") }
    static var insertTable: String { String(localized: "insert_table", defaultValue: "Size") }
    static var insertTableHint: String { String(localized: "insert_table_hint", defaultValue: "Point at a size") }
    static func insertTableSize(_ a1: Int, _ a2: Int) -> String { String(format: String(localized: "insert_table_size", defaultValue: "%1$ld by %2$ld"), a1, a2) }
    static var insertFetching: String { String(localized: "insert_fetching", defaultValue: "Getting the preview…") }
    static var selectionLink: String { String(localized: "selection_link", defaultValue: "Link") }
    static var selectionTable: String { String(localized: "selection_table", defaultValue: "Rows and columns") }
    static var linkTitle: String { String(localized: "link_title", defaultValue: "Link to") }
    static var linkPage: String { String(localized: "link_page", defaultValue: "Page") }
    static var linkWeb: String { String(localized: "link_web", defaultValue: "Web address") }
    static func linkPageNumber(_ a1: Int) -> String { String(format: String(localized: "link_page_number", defaultValue: "Page %1$ld"), a1) }
    static var linkApply: String { String(localized: "link_apply", defaultValue: "Link") }
    static var linkRemove: String { String(localized: "link_remove", defaultValue: "Remove link") }
    static var linkGone: String { String(localized: "link_gone", defaultValue: "That page is no longer in this notebook") }
    static var tableAddRow: String { String(localized: "table_add_row", defaultValue: "Add a row") }
    static var tableAddColumn: String { String(localized: "table_add_column", defaultValue: "Add a column") }
    static var tableRemoveRow: String { String(localized: "table_remove_row", defaultValue: "Remove the last row") }
    static var tableRemoveColumn: String { String(localized: "table_remove_column", defaultValue: "Remove the last column") }
    static var tableHeader: String { String(localized: "table_header", defaultValue: "Heading row") }
    static var selectionArrange: String { String(localized: "selection_arrange", defaultValue: "Arrange") }
    static var selectionStyle: String { String(localized: "selection_style", defaultValue: "Style") }
    static var panelShape: String { String(localized: "panel_shape", defaultValue: "Shape") }
    static var arrangeToFront: String { String(localized: "arrange_to_front", defaultValue: "Bring to front") }
    static var arrangeForward: String { String(localized: "arrange_forward", defaultValue: "Bring forward") }
    static var arrangeBackward: String { String(localized: "arrange_backward", defaultValue: "Send backward") }
    static var arrangeToBack: String { String(localized: "arrange_to_back", defaultValue: "Send to back") }
    static var toolArrow: String { String(localized: "tool_arrow", defaultValue: "Arrows and lines") }
    static var shapeDiamond: String { String(localized: "shape_diamond", defaultValue: "Diamond") }
    static var templatesLines: String { String(localized: "templates_lines", defaultValue: "Lines") }
    static var templatesArrowStickers: String { String(localized: "templates_arrow_stickers", defaultValue: "Arrow stickers") }
    static var panelStroke: String { String(localized: "panel_stroke", defaultValue: "Stroke") }
    static var panelBackground: String { String(localized: "panel_background", defaultValue: "Background") }
    static var panelFill: String { String(localized: "panel_fill", defaultValue: "Fill") }
    static var panelStrokeWidth: String { String(localized: "panel_stroke_width", defaultValue: "Stroke width") }
    static var panelStrokeStyle: String { String(localized: "panel_stroke_style", defaultValue: "Stroke style") }
    static var panelSloppiness: String { String(localized: "panel_sloppiness", defaultValue: "Sloppiness") }
    static var panelEdges: String { String(localized: "panel_edges", defaultValue: "Edges") }
    static var panelOpacity: String { String(localized: "panel_opacity", defaultValue: "Opacity") }
    static var panelArrowType: String { String(localized: "panel_arrow_type", defaultValue: "Arrow type") }
    static var panelArrowheads: String { String(localized: "panel_arrowheads", defaultValue: "Arrowheads") }
    static var panelArrowStart: String { String(localized: "panel_arrow_start", defaultValue: "Start") }
    static var panelArrowEnd: String { String(localized: "panel_arrow_end", defaultValue: "End") }
    static var widthThin: String { String(localized: "width_thin", defaultValue: "Thin") }
    static var widthBold: String { String(localized: "width_bold", defaultValue: "Bold") }
    static var widthExtraBold: String { String(localized: "width_extra_bold", defaultValue: "Extra bold") }
    static var styleSolid: String { String(localized: "style_solid", defaultValue: "Solid") }
    static var styleDashed: String { String(localized: "style_dashed", defaultValue: "Dashed") }
    static var styleDotted: String { String(localized: "style_dotted", defaultValue: "Dotted") }
    static var sloppinessArchitect: String { String(localized: "sloppiness_architect", defaultValue: "Architect") }
    static var sloppinessArtist: String { String(localized: "sloppiness_artist", defaultValue: "Artist") }
    static var sloppinessCartoonist: String { String(localized: "sloppiness_cartoonist", defaultValue: "Cartoonist") }
    static var edgesSharp: String { String(localized: "edges_sharp", defaultValue: "Sharp") }
    static var edgesRound: String { String(localized: "edges_round", defaultValue: "Round") }
    static var fillHachure: String { String(localized: "fill_hachure", defaultValue: "Hachure") }
    static var fillCrossHatch: String { String(localized: "fill_cross_hatch", defaultValue: "Cross-hatch") }
    static var fillSolid: String { String(localized: "fill_solid", defaultValue: "Solid") }
    static var backgroundNone: String { String(localized: "background_none", defaultValue: "No background") }
    static func backgroundColour(_ a1: Int) -> String { String(format: String(localized: "background_colour", defaultValue: "Background %1$ld"), a1) }
    static var arrowStraight: String { String(localized: "arrow_straight", defaultValue: "Straight arrow") }
    static var arrowCurved: String { String(localized: "arrow_curved", defaultValue: "Curved arrow") }
    static var arrowElbow: String { String(localized: "arrow_elbow", defaultValue: "Elbow arrow") }
    static var headNone: String { String(localized: "head_none", defaultValue: "None") }
    static var headArrow: String { String(localized: "head_arrow", defaultValue: "Arrow") }
    static var headTriangle: String { String(localized: "head_triangle", defaultValue: "Triangle") }
    static var headDot: String { String(localized: "head_dot", defaultValue: "Dot") }
    static var headBar: String { String(localized: "head_bar", defaultValue: "Bar") }
    static var appearanceTitle: String { String(localized: "appearance_title", defaultValue: "Appearance") }
    static var appearanceSystem: String { String(localized: "appearance_system", defaultValue: "Match the system") }
    static var appearanceLight: String { String(localized: "appearance_light", defaultValue: "Light") }
    static var appearanceDark: String { String(localized: "appearance_dark", defaultValue: "Dark") }
    static var libraryImporting: String { String(localized: "library_importing", defaultValue: "Bringing in your PDF") }
    static var libraryFavouriteMark: String { String(localized: "library_favourite_mark", defaultValue: "Favourite") }
    static func libraryDayAndTime(_ a1: String, _ a2: String) -> String { String(format: String(localized: "library_day_and_time", defaultValue: "%1$@, %2$@"), a1, a2) }
    static func libraryPageCount(_ count: Int) -> String {
        count == 1 ? String(format: String(localized: "library_page_count.one", defaultValue: "%ld page"), count)
            : String(format: String(localized: "library_page_count.other", defaultValue: "%ld pages"), count)
    }
    static func libraryNotebookCount(_ count: Int) -> String {
        count == 1 ? String(format: String(localized: "library_notebook_count.one", defaultValue: "%ld notebook"), count)
            : String(format: String(localized: "library_notebook_count.other", defaultValue: "%ld notebooks"), count)
    }
    static func libraryFolderCount(_ count: Int) -> String {
        count == 1 ? String(format: String(localized: "library_folder_count.one", defaultValue: "%ld folder"), count)
            : String(format: String(localized: "library_folder_count.other", defaultValue: "%ld folders"), count)
    }
    static func libraryFoundCount(_ count: Int) -> String {
        count == 1 ? String(format: String(localized: "library_found_count.one", defaultValue: "%ld notebook found"), count)
            : String(format: String(localized: "library_found_count.other", defaultValue: "%ld notebooks found"), count)
    }
    static func notebookMenu(_ a1: String) -> String { String(format: String(localized: "notebook_menu", defaultValue: "Options for %1$@"), a1) }
    static var notebookRename: String { String(localized: "notebook_rename", defaultValue: "Rename") }
    static var notebookDuplicate: String { String(localized: "notebook_duplicate", defaultValue: "Duplicate") }
    static var notebookMove: String { String(localized: "notebook_move", defaultValue: "Move to folder") }
    static var notebookFavouriteAdd: String { String(localized: "notebook_favourite_add", defaultValue: "Add to favourites") }
    static var notebookFavouriteRemove: String { String(localized: "notebook_favourite_remove", defaultValue: "Remove from favourites") }
    static var notebookTrash: String { String(localized: "notebook_trash", defaultValue: "Move to trash") }
    static var notebookRestore: String { String(localized: "notebook_restore", defaultValue: "Restore") }
    static var notebookDeleteForever: String { String(localized: "notebook_delete_forever", defaultValue: "Delete for good") }
    static func notebookCopyTitle(_ a1: String) -> String { String(format: String(localized: "notebook_copy_title", defaultValue: "%1$@ copy"), a1) }
    static var notebookCoverColour: String { String(localized: "notebook_cover_colour", defaultValue: "Cover colour") }
    static func folderMenu(_ a1: String) -> String { String(format: String(localized: "folder_menu", defaultValue: "Options for folder %1$@"), a1) }
    static var folderRename: String { String(localized: "folder_rename", defaultValue: "Rename folder") }
    static var folderMove: String { String(localized: "folder_move", defaultValue: "Move to folder") }
    static func libraryMovedTo(_ a1: String) -> String { String(format: String(localized: "library_moved_to", defaultValue: "Moved to %1$@"), a1) }
    static var libraryMovedUndo: String { String(localized: "library_moved_undo", defaultValue: "Undo") }
    static var folderColour: String { String(localized: "folder_colour", defaultValue: "Folder colour") }
    static func folderColourLabel(_ a1: Int) -> String { String(format: String(localized: "folder_colour_label", defaultValue: "Folder colour %1$ld"), a1) }
    static var folderEmpty: String { String(localized: "folder_empty", defaultValue: "Empty") }
    static var folderDelete: String { String(localized: "folder_delete", defaultValue: "Delete folder") }
    static var folderDefaultName: String { String(localized: "folder_default_name", defaultValue: "Folder") }
    static var folderTopLevel: String { String(localized: "folder_top_level", defaultValue: "Library (no folder)") }
    static var dialogNewNotebookTitle: String { String(localized: "dialog_new_notebook_title", defaultValue: "New notebook") }
    static var dialogPaper: String { String(localized: "dialog_paper", defaultValue: "Paper") }
    static var dialogPaperTone: String { String(localized: "dialog_paper_tone", defaultValue: "Paper colour") }
    static var dialogCover: String { String(localized: "dialog_cover", defaultValue: "Cover") }
    static var dialogSize: String { String(localized: "dialog_size", defaultValue: "Size") }
    static var dialogRenameTitle: String { String(localized: "dialog_rename_title", defaultValue: "Rename notebook") }
    static var dialogRenameFolderTitle: String { String(localized: "dialog_rename_folder_title", defaultValue: "Rename folder") }
    static var dialogNewFolderTitle: String { String(localized: "dialog_new_folder_title", defaultValue: "New folder") }
    static var dialogMoveTitle: String { String(localized: "dialog_move_title", defaultValue: "Move to folder") }
    static var dialogDeleteForeverTitle: String { String(localized: "dialog_delete_forever_title", defaultValue: "Delete this notebook for good?") }
    static func dialogDeleteForeverBody(_ a1: String) -> String { String(format: String(localized: "dialog_delete_forever_body", defaultValue: "%1$@ and everything written in it will be gone. This cannot be undone."), a1) }
    static var dialogEmptyTrashTitle: String { String(localized: "dialog_empty_trash_title", defaultValue: "Empty the trash?") }
    static func dialogEmptyTrashBody(_ count: Int) -> String {
        count == 1 ? String(format: String(localized: "dialog_empty_trash_body.one", defaultValue: "%ld notebook will be deleted for good. This cannot be undone."), count)
            : String(format: String(localized: "dialog_empty_trash_body.other", defaultValue: "%ld notebooks will be deleted for good. This cannot be undone."), count)
    }
    static var dialogDeleteFolderTitle: String { String(localized: "dialog_delete_folder_title", defaultValue: "Delete this folder?") }
    static var dialogDeleteFolderBody: String { String(localized: "dialog_delete_folder_body", defaultValue: "The notebooks inside are kept. They move up one level.") }
    static var paperBlank: String { String(localized: "paper_blank", defaultValue: "Blank") }
    static var paperRuled: String { String(localized: "paper_ruled", defaultValue: "Ruled") }
    static var paperGrid: String { String(localized: "paper_grid", defaultValue: "Grid") }
    static var paperDots: String { String(localized: "paper_dots", defaultValue: "Dots") }
    static var paperCornell: String { String(localized: "paper_cornell", defaultValue: "Cornell") }
    static var toneWhite: String { String(localized: "tone_white", defaultValue: "White") }
    static var toneIvory: String { String(localized: "tone_ivory", defaultValue: "Ivory") }
    static var toneMist: String { String(localized: "tone_mist", defaultValue: "Mist") }
    static var toneNight: String { String(localized: "tone_night", defaultValue: "Night") }
    static var sizeA4: String { String(localized: "size_a4", defaultValue: "A4") }
    static var sizeLetter: String { String(localized: "size_letter", defaultValue: "Letter") }
    static var orientationPortrait: String { String(localized: "orientation_portrait", defaultValue: "Portrait") }
    static var orientationLandscape: String { String(localized: "orientation_landscape", defaultValue: "Landscape") }
    static func coverColourLabel(_ a1: Int) -> String { String(format: String(localized: "cover_colour_label", defaultValue: "Cover colour %1$ld"), a1) }
    static var importFailedTitle: String { String(localized: "import_failed_title", defaultValue: "That PDF did not come in") }
    static var importTooLarge: String { String(localized: "import_too_large", defaultValue: "That PDF is larger than 512 MB, which is more than Bansho can take in.") }
    static var importProtected: String { String(localized: "import_protected", defaultValue: "That PDF is locked with a password. Unlock it first, then import it.") }
    static var importNotPdf: String { String(localized: "import_not_pdf", defaultValue: "That file is not a PDF.") }
    static var importEmpty: String { String(localized: "import_empty", defaultValue: "That PDF has no pages.") }
    static var importTooManyPages: String { String(localized: "import_too_many_pages", defaultValue: "That PDF has more than 3000 pages, which is more than Bansho can take in.") }
    static var importUnreadable: String { String(localized: "import_unreadable", defaultValue: "That PDF could not be read. The file may be damaged.") }
    static var editorMissing: String { String(localized: "editor_missing", defaultValue: "This notebook is no longer here.") }
    static var editorBackToLibrary: String { String(localized: "editor_back_to_library", defaultValue: "Back to library") }
    static var editorUndo: String { String(localized: "editor_undo", defaultValue: "Undo") }
    static var editorRedo: String { String(localized: "editor_redo", defaultValue: "Redo") }
    static var editorPages: String { String(localized: "editor_pages", defaultValue: "Pages") }
    static var editorAddPage: String { String(localized: "editor_add_page", defaultValue: "Add page") }
    static func editorPageIndicator(_ a1: Int, _ a2: Int) -> String { String(format: String(localized: "editor_page_indicator", defaultValue: "%1$ld of %2$ld"), a1, a2) }
    static func editorPageNumber(_ a1: Int) -> String { String(format: String(localized: "editor_page_number", defaultValue: "Page %1$ld"), a1) }
    static func editorZoom(_ a1: Int) -> String { String(format: String(localized: "editor_zoom", defaultValue: "%1$ld%%"), a1) }
    static var editorSaveFailed: String { String(localized: "editor_save_failed", defaultValue: "Your last changes could not be saved. Free up some storage, then keep writing.") }
    static var editorCanvas: String { String(localized: "editor_canvas", defaultValue: "Page") }
    static var toolPen: String { String(localized: "tool_pen", defaultValue: "Pen") }
    static var toolBallpoint: String { String(localized: "tool_ballpoint", defaultValue: "Ballpoint") }
    static var toolHighlighter: String { String(localized: "tool_highlighter", defaultValue: "Highlighter") }
    static var toolEraser: String { String(localized: "tool_eraser", defaultValue: "Eraser") }
    static var toolLasso: String { String(localized: "tool_lasso", defaultValue: "Lasso select") }
    static var toolShape: String { String(localized: "tool_shape", defaultValue: "Shapes") }
    static func toolColour(_ a1: Int) -> String { String(format: String(localized: "tool_colour", defaultValue: "Colour %1$ld"), a1) }
    static var toolColourChoose: String { String(localized: "tool_colour_choose", defaultValue: "Choose a colour") }
    static var colourAny: String { String(localized: "colour_any", defaultValue: "Any colour") }
    static var fillNone: String { String(localized: "fill_none", defaultValue: "No fill") }
    static var selectionFill: String { String(localized: "selection_fill", defaultValue: "Fill") }
    static func fillColour(_ a1: Int) -> String { String(format: String(localized: "fill_colour", defaultValue: "Fill %1$ld"), a1) }
    static func textSizePoints(_ a1: Int) -> String { String(format: String(localized: "text_size_points", defaultValue: "%1$ld pt"), a1) }
    static var writeToType: String { String(localized: "write_to_type", defaultValue: "Write to type") }
    static var writeToTypeOff: String { String(localized: "write_to_type_off", defaultValue: "Write beside a box of words with the pen, and your writing is typed into it.") }
    static var writeToTypePreparing: String { String(localized: "write_to_type_preparing", defaultValue: "Getting the handwriting reader…") }
    static var writeToTypeReady: String { String(localized: "write_to_type_ready", defaultValue: "Write beside the box with the pen; your words are typed in.") }
    static var writeToTypeFailed: String { String(localized: "write_to_type_failed", defaultValue: "The handwriting reader could not be fetched. Turn this on again to retry.") }
    static func writeToTypeNotice(_ a1: String) -> String { String(format: String(localized: "write_to_type_notice", defaultValue: "Bansho reads your writing on this tablet with Google's ML Kit. Turning this on fetches Google's handwriting reader for %1$@ once, about 20 MB.\n\nWhile it is on, ML Kit sends Google usage diagnostics: the device model, the app's version, an identifier for this install, the language and timings. Your writing is not sent. You can turn it off here at any time."), a1) }
    static var writeToTypeAccept: String { String(localized: "write_to_type_accept", defaultValue: "Turn on") }
    static var writeToTypeDecline: String { String(localized: "write_to_type_decline", defaultValue: "Not now") }
    static var selectionRemoveBackground: String { String(localized: "selection_remove_background", defaultValue: "Remove background") }
    static var cutoutNoticeTitle: String { String(localized: "cutout_notice_title", defaultValue: "Remove the background?") }
    static var cutoutNotice: String { String(localized: "cutout_notice", defaultValue: "Bansho finds what a picture is of with Google's subject finder, part of ML Kit, run on this tablet through Google Play services. The first time, Play services fetches the finder. While it runs, ML Kit sends Google usage diagnostics: the device model, the app's version, an identifier for this install and timings. Your picture is not sent. The original picture is kept, so Undo brings it back.") }
    static var cutoutAgree: String { String(localized: "cutout_agree", defaultValue: "Remove") }
    static var cutoutWorking: String { String(localized: "cutout_working", defaultValue: "Removing the background") }
    static var cutoutFailedTitle: String { String(localized: "cutout_failed_title", defaultValue: "The background stayed") }
    static var cutoutMissing: String { String(localized: "cutout_missing", defaultValue: "This picture's file is not on this tablet yet. Try again once it has synced.") }
    static var cutoutNothing: String { String(localized: "cutout_nothing", defaultValue: "Nothing in this picture stood out from its background.") }
    static var cutoutUnavailable: String { String(localized: "cutout_unavailable", defaultValue: "Google's subject finder could not be reached. It needs Google Play services, and a connection the first time.") }
    static var writeToTypeOfferTitle: String { String(localized: "write_to_type_offer_title", defaultValue: "Type what you write?") }
    static func writeToTypeOffer(_ a1: String) -> String { String(format: String(localized: "write_to_type_offer", defaultValue: "Writing beside a box of words can be typed into it. Bansho reads your writing on this tablet with Google's ML Kit: turning this on fetches Google's handwriting reader for %1$@ once, about 20 MB, and while it is on ML Kit sends Google usage diagnostics (the device model, the app's version, an identifier for this install, the language and timings). Your writing is not sent. You can turn it off on the text tool's card at any time."), a1) }
    static var colourAnyClose: String { String(localized: "colour_any_close", defaultValue: "Close the colour picker") }
    static var colourField: String { String(localized: "colour_field", defaultValue: "Shade") }
    static var colourHue: String { String(localized: "colour_hue", defaultValue: "Hue") }
    static func toolPaletteColour(_ a1: Int) -> String { String(format: String(localized: "tool_palette_colour", defaultValue: "Palette colour %1$ld"), a1) }
    static func toolWidth(_ a1: Int) -> String { String(format: String(localized: "tool_width", defaultValue: "Width %1$ld"), a1) }
    static var eraserWhole: String { String(localized: "eraser_whole", defaultValue: "Whole stroke") }
    static var eraserPrecise: String { String(localized: "eraser_precise", defaultValue: "Precise") }
    static func eraserSize(_ a1: Int) -> String { String(format: String(localized: "eraser_size", defaultValue: "Eraser size %1$ld"), a1) }
    static var shapeLine: String { String(localized: "shape_line", defaultValue: "Line") }
    static var shapeArrow: String { String(localized: "shape_arrow", defaultValue: "Arrow") }
    static var shapeRectangle: String { String(localized: "shape_rectangle", defaultValue: "Rectangle") }
    static var shapeEllipse: String { String(localized: "shape_ellipse", defaultValue: "Ellipse") }
    static var shapeTriangle: String { String(localized: "shape_triangle", defaultValue: "Triangle") }
    static var lassoHint: String { String(localized: "lasso_hint", defaultValue: "Tap a thing to pick it up, or draw a loop around several.") }
    static func zoomReset(_ a1: Int) -> String { String(format: String(localized: "zoom_reset", defaultValue: "Zoom %1$ld%%. Tap to fit the page to the width."), a1) }
    static var toolsLabel: String { String(localized: "tools_label", defaultValue: "Tools") }
    static var trayPaper: String { String(localized: "tray_paper", defaultValue: "Paper") }
    static var trayPicture: String { String(localized: "tray_picture", defaultValue: "Add picture") }
    static var toolText: String { String(localized: "tool_text", defaultValue: "Text") }
    static func textSize(_ a1: Int) -> String { String(format: String(localized: "text_size", defaultValue: "Letter size %1$ld"), a1) }
    static var panelTextSize: String { String(localized: "panel_text_size", defaultValue: "Letter size") }
    static var textFont: String { String(localized: "text_font", defaultValue: "Font") }
    static var textBold: String { String(localized: "text_bold", defaultValue: "Bold") }
    static var textItalic: String { String(localized: "text_italic", defaultValue: "Italic") }
    static var textUnderline: String { String(localized: "text_underline", defaultValue: "Underline") }
    static var textStrike: String { String(localized: "text_strike", defaultValue: "Strike through") }
    static var textAlignStart: String { String(localized: "text_align_start", defaultValue: "Lines start at the left") }
    static var textAlignCenter: String { String(localized: "text_align_center", defaultValue: "Lines centred") }
    static var textAlignEnd: String { String(localized: "text_align_end", defaultValue: "Lines end at the right") }
    static var textSizeSmaller: String { String(localized: "text_size_smaller", defaultValue: "Smaller letters") }
    static var textSizeLarger: String { String(localized: "text_size_larger", defaultValue: "Larger letters") }
    static var fontGroupSans: String { String(localized: "font_group_sans", defaultValue: "Sans serif") }
    static var fontGroupSerif: String { String(localized: "font_group_serif", defaultValue: "Serif") }
    static var fontGroupMono: String { String(localized: "font_group_mono", defaultValue: "Monospace") }
    static var fontGroupHandwriting: String { String(localized: "font_group_handwriting", defaultValue: "Handwriting") }
    static var fontGroupDisplay: String { String(localized: "font_group_display", defaultValue: "Display") }
    static var pictureFailedTitle: String { String(localized: "picture_failed_title", defaultValue: "That picture did not come in") }
    static var pictureTooLarge: String { String(localized: "picture_too_large", defaultValue: "It is larger than 40 MB.") }
    static var pictureNotPicture: String { String(localized: "picture_not_picture", defaultValue: "It is not a picture this app can read.") }
    static var pictureUnreadable: String { String(localized: "picture_unreadable", defaultValue: "It could not be read. Try saving it to the device first.") }
    static var trayStickers: String { String(localized: "tray_stickers", defaultValue: "Stickers") }
    static var trayArrows: String { String(localized: "tray_arrows", defaultValue: "Arrows") }
    static func trayShape(_ a1: String) -> String { String(format: String(localized: "tray_shape", defaultValue: "%1$@ shape"), a1) }
    static var templatesStickers: String { String(localized: "templates_stickers", defaultValue: "Stickers") }
    static var templatesSearchClose: String { String(localized: "templates_search_close", defaultValue: "Close sticker search") }
    static var templatesSearchHint: String { String(localized: "templates_search_hint", defaultValue: "Type a name to find a sticker.") }
    static func templatesPack(_ a1: String) -> String { String(format: String(localized: "templates_pack", defaultValue: "%1$@ pack"), a1) }
    static func templatesStickerCount(_ count: Int) -> String {
        count == 1 ? String(format: String(localized: "templates_sticker_count.one", defaultValue: "%ld sticker"), count)
            : String(format: String(localized: "templates_sticker_count.other", defaultValue: "%ld stickers"), count)
    }
    static var paperRuling: String { String(localized: "paper_ruling", defaultValue: "Ruling") }
    static var templatesArrows: String { String(localized: "templates_arrows", defaultValue: "Arrows") }
    static var templatesArrowAsDrawn: String { String(localized: "templates_arrow_as_drawn", defaultValue: "Arrows as drawn") }
    static func templatesArrowColour(_ a1: Int) -> String { String(format: String(localized: "templates_arrow_colour", defaultValue: "Arrow colour %1$ld"), a1) }
    static var templatesSearch: String { String(localized: "templates_search", defaultValue: "Search stickers") }
    static var templatesNoneFound: String { String(localized: "templates_none_found", defaultValue: "No sticker is called that.") }
    static var trayToolSettings: String { String(localized: "tray_tool_settings", defaultValue: "Tool settings") }
    static var panelClose: String { String(localized: "panel_close", defaultValue: "Close") }
    static var panelThickness: String { String(localized: "panel_thickness", defaultValue: "Thickness") }
    static var panelThinner: String { String(localized: "panel_thinner", defaultValue: "Thinner") }
    static var panelThicker: String { String(localized: "panel_thicker", defaultValue: "Thicker") }
    static var panelSize: String { String(localized: "panel_size", defaultValue: "Size") }
    static var panelEraseWhole: String { String(localized: "panel_erase_whole", defaultValue: "Erase the whole stroke") }
    static var panelClearPage: String { String(localized: "panel_clear_page", defaultValue: "Clear this page") }
    static var panelColour: String { String(localized: "panel_colour", defaultValue: "Colour") }
    static var panelSwap: String { String(localized: "panel_swap", defaultValue: "Swap the chosen colour for") }
    static var trayScrollOn: String { String(localized: "tray_scroll_on", defaultValue: "More options") }
    static var trayScrollBack: String { String(localized: "tray_scroll_back", defaultValue: "Earlier options") }
    static var pagesTitle: String { String(localized: "pages_title", defaultValue: "Pages") }
    static var pagesAddLast: String { String(localized: "pages_add_last", defaultValue: "Add a page at the end") }
    static var pagesClose: String { String(localized: "pages_close", defaultValue: "Close pages") }
    static func pageCurrent(_ a1: Int) -> String { String(format: String(localized: "page_current", defaultValue: "Page %1$ld, current page"), a1) }
    static var paperApply: String { String(localized: "paper_apply", defaultValue: "Use this paper") }
    static var exportDoneTitle: String { String(localized: "export_done_title", defaultValue: "PDF ready") }
    static var exportTitle: String { String(localized: "export_title", defaultValue: "Sharing as PDF") }
    static var selectionDelete: String { String(localized: "selection_delete", defaultValue: "Delete") }
    static var selectionDuplicate: String { String(localized: "selection_duplicate", defaultValue: "Duplicate") }
    static var selectionColour: String { String(localized: "selection_colour", defaultValue: "Colour") }
    static var selectionDone: String { String(localized: "selection_done", defaultValue: "Done") }
    static var menuExportPdf: String { String(localized: "menu_export_pdf", defaultValue: "Share as PDF") }
    static var menuFitWidth: String { String(localized: "menu_fit_width", defaultValue: "Fit page to width") }
    static var menuFingerTitle: String { String(localized: "menu_finger_title", defaultValue: "Fingers") }
    static var menuFingerAuto: String { String(localized: "menu_finger_auto", defaultValue: "Draw until a pen is used") }
    static var menuFingerDraw: String { String(localized: "menu_finger_draw", defaultValue: "Always draw") }
    static var menuFingerNavigate: String { String(localized: "menu_finger_navigate", defaultValue: "Only move the page") }
    static var menuPaper: String { String(localized: "menu_paper", defaultValue: "Change paper") }
    static var editorLock: String { String(localized: "editor_lock", defaultValue: "Lock editing") }
    static var editorUnlock: String { String(localized: "editor_unlock", defaultValue: "Unlock editing") }
    static var editorLockedNote: String { String(localized: "editor_locked_note", defaultValue: "View only") }
    static var editorUnlockShort: String { String(localized: "editor_unlock_short", defaultValue: "Unlock") }
    static var menuViewTitle: String { String(localized: "menu_view_title", defaultValue: "View") }
    static var menuViewVertical: String { String(localized: "menu_view_vertical", defaultValue: "Vertical view") }
    static var menuViewHorizontal: String { String(localized: "menu_view_horizontal", defaultValue: "Horizontal view") }
    static var menuEditorMore: String { String(localized: "menu_editor_more", defaultValue: "Notebook options") }
    static var pageAddAfter: String { String(localized: "page_add_after", defaultValue: "Add page after") }
    static var pageDuplicate: String { String(localized: "page_duplicate", defaultValue: "Duplicate page") }
    static var pageMoveUp: String { String(localized: "page_move_up", defaultValue: "Move up") }
    static var pageMoveDown: String { String(localized: "page_move_down", defaultValue: "Move down") }
    static var pageDelete: String { String(localized: "page_delete", defaultValue: "Delete page") }
    static func pageOptions(_ a1: Int) -> String { String(format: String(localized: "page_options", defaultValue: "Options for page %1$ld"), a1) }
    static var pagePaperTitle: String { String(localized: "page_paper_title", defaultValue: "Paper for this page") }
    static func exportWorking(_ a1: Int, _ a2: Int) -> String { String(format: String(localized: "export_working", defaultValue: "Writing PDF, page %1$ld of %2$ld"), a1, a2) }
    static var exportFailed: String { String(localized: "export_failed", defaultValue: "The PDF could not be written. Check that there is storage left.") }
    static var exportTooLarge: String { String(localized: "export_too_large", defaultValue: "This notebook has too many imported pages to share as one PDF yet.") }
    static var exportReduced: String { String(localized: "export_reduced", defaultValue: "Imported pages were written at reduced sharpness to fit in memory.") }
}
