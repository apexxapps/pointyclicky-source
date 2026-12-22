// Android: services/GOGStandIn.kt (android/app/src/main/java/app/apexx/pointyclicky/)
#if DEBUG
import Foundation

/// Dev: `-gog-stand-in ok|refused|broken` puts a page of our own where GOG's sign-in goes, so the
/// whole way from the two-step code to Connected runs with no GOG account and nothing asked of
/// GOG. The page submits itself ten seconds after it was last in front, by the redirect GOG's
/// own page ends with: time to leave the app for the code, as a player does, and come back.
/// `ok` connects (as `-gog-fake`: "guybrush", this run only), `refused` is GOG turning the code
/// down, `broken` the page itself failing.
@MainActor struct GOGStandIn {
    let answer: String
    static let now = DevArgs.value("-gog-stand-in").map(GOGStandIn.init)

    var accepts: Bool { answer == "ok" }

    var page: String {
        let next = answer == "broken" ? "https://stand-in.invalid/" : GOGAccount.redirect + "&code=stand-in"
        return """
        <html><body style="font:20px -apple-system;padding:24px"><h2>Two-step code</h2><p>A stand-in, not GOG.</p>
        <input id="code" inputmode="numeric" value="1234"><p id="left"></p><script>
        var left = 10;
        document.addEventListener('visibilitychange', function () { left = 10; });
        setInterval(function () {
            if (document.hidden || left < 0) return;
            document.getElementById('left').textContent = 'Submits in ' + left;
            if (left-- === 0) location.href = '\(next)';
        }, 1000);
        </script></body></html>
        """
    }
}
#endif
