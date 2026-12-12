import Foundation
import SwiftUI

// How sync stands, as Android's ui/library/SyncMark.kt shows it: one short
// line, a pill at the head of the library beside search, and the orbit that
// marks sync wherever it shows.

/// How sync stands, boiled down to what the mark at the head of the library shows.
enum SyncLook: Equatable {
    case synced
    case waiting
    case syncing
    case offline
    case trouble
}

func syncLook(_ status: CloudSync.Status) -> SyncLook {
    if status.problem == .offline { return .offline }
    if status.problem != nil { return .trouble }
    if status.syncing { return .syncing }
    if status.lastSync == nil { return .waiting }
    return .synced
}

/// The time now in Unix milliseconds, as Android's `System.currentTimeMillis()`.
func nowMillis() -> Int64 { Int64((Date().timeIntervalSince1970 * 1000).rounded()) }

/// How sync stands, in one short line, and the colour to say it in: the same
/// words the mark reads out and the Sync dialog shows under the account.
func syncLine(_ status: CloudSync.Status, now: Int64 = nowMillis()) -> (text: String, colour: Color) {
    if let problem = status.problem {
        let text = switch problem {
        case .signIn: S.syncProblemSignIn
        case .offline: S.syncProblemOffline
        case .full: S.syncProblemFull
        case .update: S.syncProblemUpdate
        case .failed: S.syncProblemFailed
        }
        return (text, problem == .offline ? Tone.quiet : Tone.danger)
    }
    if status.syncing { return (S.syncWorking, Tone.quiet) }
    if status.waitingFiles > 0 { return (S.syncWaitingFiles(status.waitingFiles), Tone.quiet) }
    guard let last = status.lastSync else { return (S.syncNotYet, Tone.quiet) }
    let ago = now - last < minuteMillis ? S.syncJustNow : relativeTimeSpan(last, now: now)
    return (S.syncUpToDate(ago), Tone.quiet)
}

private let minuteMillis: Int64 = 60_000

/// When `time` was, said against `now` as Android's
/// `DateUtils.getRelativeTimeSpanString(time, now, MINUTE_IN_MILLIS, 0)` says
/// it: whole minutes under an hour, whole hours under a day, days under a
/// week ("yesterday" for one), and past that the date itself, with its year
/// when it is not this one.
func relativeTimeSpan(_ time: Int64, now: Int64, calendar: Calendar = .current) -> String {
    let hour = 60 * minuteMillis
    let day = 24 * hour
    let week = 7 * day
    let duration = abs(now - time)
    let sign = now >= time ? -1 : 1
    let formatter = RelativeDateTimeFormatter()
    formatter.unitsStyle = .full
    formatter.dateTimeStyle = .numeric
    formatter.calendar = calendar
    if duration < hour {
        return formatter.localizedString(from: DateComponents(minute: sign * Int(duration / minuteMillis)))
    }
    if duration < day {
        return formatter.localizedString(from: DateComponents(hour: sign * Int(duration / hour)))
    }
    let then = Date(timeIntervalSince1970: Double(time) / 1000)
    let today = Date(timeIntervalSince1970: Double(now) / 1000)
    if duration < week {
        // Calendar days, as Android counts them: last night before midnight is yesterday.
        let days = abs(calendar.dateComponents([.day], from: calendar.startOfDay(for: then), to: calendar.startOfDay(for: today)).day ?? 0)
        if days == 1 { formatter.dateTimeStyle = .named }
        return formatter.localizedString(from: DateComponents(day: sign * days))
    }
    let sameYear = calendar.component(.year, from: then) == calendar.component(.year, from: today)
    let dates = DateFormatter()
    dates.calendar = calendar
    dates.setLocalizedDateFormatFromTemplate(sameYear ? "MMMMd" : "yMMMMd")
    return dates.string(from: then)
}

/// The pill's height, the same as the search pill it sits beside.
private let pillHeight: CGFloat = 48

/// The mark that floats at the head of the library beside search once an
/// account is connected: the orbit, closed with a tick when everything is up
/// and turning while a sync runs, and a short word beside it only when
/// something needs the person. Tapping it opens the Sync dialog.
struct SyncPill: View {
    let status: CloudSync.Status
    let action: () -> Void

    var body: some View {
        let look = syncLook(status)
        let word: String? = switch status.problem {
        case nil: nil
        case .offline: S.syncMarkOffline
        case .signIn: S.syncMarkSignIn
        case .full: S.syncMarkFull
        case .update: S.syncMarkUpdate
        case .failed: S.syncMarkFailed
        }
        let colour: Color = switch look {
        case .trouble: Tone.danger
        case .offline: Tone.body
        default: Tone.ink
        }
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    HStack(spacing: 0) {
                        SyncGlyph(look: look, colour: colour, size: 24)
                        if let word {
                            Color.clear.frame(width: 8, height: 1)
                            Text(word)
                                .font(BanshoType.action)
                                .foregroundStyle(colour)
                                .lineLimit(1)
                                .truncationMode(.tail)
                        }
                    }
                    .padding(.leading, 12)
                    .padding(.trailing, word == nil ? 12 : 18)
                    .frame(minWidth: pillHeight, minHeight: pillHeight, maxHeight: pillHeight)
                    .background(pressed ? Tone.field : Tone.surface, in: Capsule())
                    .overlay(Capsule().strokeBorder(Tone.line, lineWidth: 1))
                    .background(Capsule().fill(Tone.surface).floatShadow())
                    .contentShape(Capsule())
                )
            })
            .accessibilityLabel(S.syncMarkLabel(syncLine(status).text))
    }
}

/// The orbit: a ring on the same 24-unit grid and 2-unit round stroke as the
/// rest of Bansho's icons. It closes with a tick when everything is up, an arc
/// runs round a faint ring while a sync runs, the ring breaks into dashes when
/// offline, and holds a mark when something needs the person.
struct SyncGlyph: View {
    let look: SyncLook
    let colour: Color
    var size: CGFloat = 24

    var body: some View {
        // The arc is always drawn; while a sync runs it only turns, once every 1.1 seconds.
        let turning = look == .syncing && !LibraryScenes.motionHeld
        TimelineView(.animation(paused: !turning)) { timeline in
            let turn = turning ? timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: orbitSeconds) / orbitSeconds * 360 : 0
            Canvas { context, canvas in
                context.scaleBy(x: canvas.width / grid, y: canvas.height / grid)
                drawOrbit(&context, turn: turn)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private func drawOrbit(_ context: inout GraphicsContext, turn: Double) {
        let centre = CGPoint(x: 12, y: 12)
        let ringRect = CGRect(x: 12 - ring, y: 12 - ring, width: ring * 2, height: ring * 2)
        let line = StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)
        switch look {
        case .synced:
            context.stroke(Path(ellipseIn: ringRect), with: .color(colour), style: line)
            context.stroke(tick, with: .color(colour), style: line)
        case .waiting, .syncing:
            context.stroke(Path(ellipseIn: ringRect), with: .color(colour.opacity(trackAlpha)), style: line)
            // From twelve o'clock, a hundred degrees round the way the clock runs.
            var arc = Path()
            arc.addArc(center: centre, radius: ring, startAngle: .degrees(-90 + turn), endAngle: .degrees(10 + turn), clockwise: false)
            context.stroke(arc, with: .color(colour), style: line)
        case .offline:
            context.stroke(
                Path(ellipseIn: ringRect),
                with: .color(colour),
                style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [2.2, 3.4])
            )
        case .trouble:
            context.stroke(Path(ellipseIn: ringRect), with: .color(colour), style: line)
            var mark = Path()
            mark.move(to: CGPoint(x: 12, y: 8.2))
            mark.addLine(to: CGPoint(x: 12, y: 12.6))
            context.stroke(mark, with: .color(colour), style: line)
            context.fill(Path(ellipseIn: CGRect(x: 12 - 1.15, y: 15.8 - 1.15, width: 2.3, height: 2.3)), with: .color(colour))
        }
    }
}

private let grid: CGFloat = 24

/// The ring's radius in grid units: the ring stands 8 from its centre, as in the menu's icon.
private let ring: CGFloat = 8

/// How strongly the ring's track shows under the arc that runs round it.
private let trackAlpha: Double = 0.25

/// How long the arc takes to run once round while a sync runs.
private let orbitSeconds: Double = 1.1

/// The tick that closes the ring, the same as the menu's icon.
private let tick: Path = {
    var path = Path()
    path.move(to: CGPoint(x: 8.6, y: 12.2))
    path.addLine(to: CGPoint(x: 10.9, y: 14.5))
    path.addLine(to: CGPoint(x: 15.4, y: 9.9))
    return path
}()
