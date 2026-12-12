import SwiftUI

// Sync with the person's Google Drive, as Android's SyncDialog and the
// "Stop syncing?" question in ui/library/LibraryDialogs.kt lay them out.

/// The Sync dialog, and the question asked before disconnecting, as one
/// window: Disconnect turns it to the question, and the question's Cancel
/// turns it back.
struct SyncDialogs: View {
    let close: () -> Void
    @State private var stopping: Bool
    @Environment(CloudSync.self) private var cloud

    init(stopping: Bool, close: @escaping () -> Void) {
        self.close = close
        _stopping = State(initialValue: stopping)
    }

    var body: some View {
        if stopping {
            ConfirmDialog(
                title: S.syncStopTitle,
                text: S.syncStopBody,
                confirm: S.syncDisconnect,
                onConfirm: {
                    close()
                    cloud.disconnect()
                },
                onDismiss: { stopping = false }
            )
        } else {
            SyncDialog(
                status: cloud.status,
                connecting: cloud.connecting,
                failure: cloud.connectFailure,
                setUp: LibraryScenes.syncSetUp ?? cloud.isSetUp,
                onConnect: { cloud.connect() },
                onSyncNow: { cloud.syncNow() },
                onDisconnect: { stopping = true },
                onDismiss: {
                    close()
                    cloud.dismissConnectFailure()
                }
            )
        }
    }
}

/// Sync with the person's Google Drive: what it does, before an account is
/// connected, and how it stands once one is.
struct SyncDialog: View {
    let status: CloudSync.Status
    let connecting: Bool
    let failure: CloudSync.ConnectFailure?
    /// False when this copy of Bansho has no Google client id: Connect says so before it is tapped.
    let setUp: Bool
    let onConnect: () -> Void
    let onSyncNow: () -> Void
    let onDisconnect: () -> Void
    let onDismiss: () -> Void
    var now: Int64 = nowMillis()

    var body: some View {
        if let account = status.account {
            connected(account)
        } else {
            BanshoDialog(title: S.syncTitleNew) {
                VStack(alignment: .leading, spacing: 0) {
                    Text(S.syncAbout).font(BanshoType.body).foregroundStyle(Tone.body).lineBox(21, size: 15)
                    Color.clear.frame(height: 12)
                    Text(S.syncHint).font(BanshoType.note).foregroundStyle(Tone.quiet).lineBox(17, size: 13)
                    if let note = connectNote(setUp: setUp, failure: failure) {
                        Color.clear.frame(height: 12)
                        Text(note)
                            .font(BanshoType.note)
                            .foregroundStyle(setUp ? Tone.danger : Tone.body)
                            .lineBox(17, size: 13)
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            } actions: {
                TextAction(S.actionNotNow, action: onDismiss)
                BanshoButton(connecting ? S.syncConnecting : S.syncConnect, weight: .primary, enabled: !connecting && setUp, action: onConnect)
            }
        }
    }

    /// Sync looks after itself: the dialog says who it syncs as and how it
    /// stands, and offers a way forward only when something is waiting on the person.
    private func connected(_ account: String) -> some View {
        let problem = status.problem
        let look = syncLook(status)
        let line = syncLine(status, now: now)
        return BanshoDialog(title: S.syncTitle) {
            HStack(spacing: 14) {
                SyncGlyph(look: look, colour: look == .trouble ? Tone.danger : Tone.ink, size: 28)
                VStack(alignment: .leading, spacing: 0) {
                    Text(account)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(Tone.ink)
                        .lineLimit(1)
                        .truncationMode(.tail)
                        .lineBox(20, size: 15, weight: .semibold)
                    Text(line.text)
                        .font(BanshoType.note)
                        .foregroundStyle(line.colour)
                        .lineBox(17, size: 13)
                }
            }
        } actions: {
            TextAction(S.syncDisconnect, color: Tone.danger, action: onDisconnect)
            if problem == .signIn {
                TextAction(S.syncSignIn, enabled: !connecting && setUp, action: onConnect)
            } else if problem == .offline || problem == .failed {
                TextAction(S.syncTryAgain, enabled: !status.syncing, action: onSyncNow)
            } else if problem == nil && status.waitingFiles > 0 {
                TextAction(S.syncSendNow, enabled: !status.syncing, action: onSyncNow)
            }
            BanshoButton(S.actionDone, weight: .primary, action: onDismiss)
        }
    }
}
