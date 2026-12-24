// Android: play/Typing.kt (android/app/src/main/java/app/apexx/pointyclicky/)
#if DEBUG
import SwiftUI

// MARK: The type box, pressed without a finger
//
// `-type-steps "wait:20 open keys:CASTLE_GATE left:3 back:2 clear send close"`:
// the type box's own keys, pressed in order through the same Typist a finger
// drives, for proving what reaches a game (the game itself is steered to its
// save screen with `-mouse-steps`, ScummVMEngine). `wait:N` seconds; `open`
// (the tray's Type); `keys:TEXT` taps each key (`_` is Space); `left:N`,
// `right:N`, `back:N` the cursor's arrows and backspace; `clear`, `send` and
// `close` those keys, each waiting until all of it has reached the game.
// `-type-lower`, `-type-hold MS` and `-type-gap MS` (GameKey) change what is sent and how fast;
// `-type-log` logs each key as it goes.

extension PlayView {
    func runTypeSteps(_ steps: String) async {
        func tap(_ key: TypeKey, times: Int = 1) async {
            for _ in 0..<times { typist?.press(key); try? await Task.sleep(for: .milliseconds(120)) }
        }
        for step in steps.split(separator: " ") {
            let parts = step.split(separator: ":", maxSplits: 1).map(String.init)
            let arg = parts.count > 1 ? parts[1] : ""
            switch parts[0] {
            case "wait": try? await Task.sleep(for: .seconds(Double(arg) ?? 1))
            case "open": openTypeBox()
            case "keys": for c in arg { await tap(.char(c == "_" ? " " : c)) }
            case "left": await tap(.left, times: Int(arg) ?? 1)
            case "right": await tap(.right, times: Int(arg) ?? 1)
            case "back": await tap(.backspace, times: Int(arg) ?? 1)
            case "clear", "send":
                let box = typist
                await tap(parts[0] == "clear" ? .clear : .send)
                await box?.settled()
            case "close":
                let box = typist
                box?.close()
                await box?.settled()
            default: AppLog.note("type-steps: unknown step %@", String(step))
            }
            AppLog.note("type-steps: %@ -> field \"%@\"", String(step), typist?.field.text ?? "(shut)")
        }
        AppLog.note("type-steps: done")
    }
}
#endif
