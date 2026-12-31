#!/bin/bash
# Twin: tools/uxlint.sh. The UX lint's Android twin: the design language (docs/STYLE.md) over
# the Kotlin, run by Gradle before every build (app/build.gradle.kts, preBuild).
#
# Only design/ and components/ may touch the pixel, draw shapes, pick colours or size type.
# Every other Kotlin file lays out through the grid words in design/Grid.kt and the
# components, so a screen cannot drift off the one resolution. The art itself is the iOS
# app's (PointyClicky/Resources), sized by the iOS lint.
#
#   android/tools/uxlint.sh        # from android/, or Gradle
set -u
cd "$(dirname "$0")/.."
src=app/src/main/java/app/apexx/pointyclicky
fail=0
check() {   # check <file> <pattern> <message>: each hit an error, comments aside
  local out
  out=$(grep -nE "$2" "$1" | grep -vE '^[0-9]+:\s*(//|\*|/\*)') || return 0
  while IFS=: read -r n _; do echo "e: $1:$n: UX lint: $3"; done <<< "$out"
  return 1
}

# Screens, play, hints, app: no pixel, no numbers, no system drawing.
while IFS= read -r f; do
  check "$f" 'LocalPx|\bpx \*|\* px\b|\bpx\)|\bpx,' "the pixel belongs to design/; use Modifier.pad(), pixels(), PixelVStack, PixelSpacer" || fail=1
  check "$f" '[0-9]\.(dp|sp)\b|\.toDp\(|\.toPx\(' "a length in dp or sp; use the grid words (Space, pad, pixels)" || fail=1
  check "$f" '(^|[^A-Za-z.])(Row|Column)\s*\(' "a plain Row/Column has no grid spacing; use PixelVStack / PixelHStack" || fail=1
  check "$f" 'LazyVerticalGrid|GridCells' "use PixelColumns for a grid" || fail=1
  check "$f" '(^|[^A-Za-z])Spacer\(' "use PixelSpacer(Space.x)" || fail=1
  check "$f" 'RectangleShape|RoundedCornerShape|CircleShape|drawRect|drawCircle|Canvas\(|\.blur\(|\.shadow\(|\.border\(' "shapes are drawn in design/ and components/ (PixelRule, NotchedRect)" || fail=1
  check "$f" '(^|[^A-Za-z])Text\(|BasicText\(|fontSize|FontFamily|MaterialTheme|Icons\.' "type goes through PixelText; icons through PixelIcon" || fail=1
  check "$f" 'Palette\.|Color\(0x|Color\.(Black|White|Gray|Red|Blue|Green|Yellow)|\.copy\(alpha|\.alpha\(' "colour comes from theme.; dimming is Overlay or theme.shroud" || fail=1
  # Tabs are always PixelTabs; PixelFilter is only for filters (STYLE.md: Tabs; iOS's uxlint the same).
  check "$f" 'PixelFilter\(.*(Tab\.|Pane\.|\btab\b|\bpane\b)' "tabs are always PixelTabs; PixelFilter is only for filters (STYLE.md: Tabs)" || fail=1
done < <(find "$src" -name '*.kt' -not -path '*/design/*' -not -path '*/components/*')

# Components draw at the pixel, but every length has a name: a Space token or the
# component's own named size, never a bare number times the pixel.
while IFS= read -r f; do
  check "$f" '\bpx \* \(?[0-9]|[0-9]+f? \* px\b' "name it: px * Space.x, or a named size on the component" || fail=1
done < <(find "$src/components" -name '*.kt')

# Nowhere at all: curves and blur, system icons.
while IFS= read -r f; do
  # Pixel shapes draw hard pixels, and an outline strokes its fill's own path, as SwiftUI's
  # `shape.stroke` on the same Shape (Twin's mapping): a stroke on a recomputed, inset staircase
  # let the tab bar's lit fill show outside its outline on the studio's Pixel (27 Nov 2026).
  if [ "$f" != "$src/design/Pixel.kt" ]; then
    check "$f" 'drawPath\(|drawscope\.Stroke|[^A-Za-z]Stroke\(' "pixel shapes draw through pixelFill / pixelOutline (design/Pixel.kt): hard pixels, the outline on the fill's own path" || fail=1
  fi
  # pixelOutline's path is a named shape the same file fills (`val shape = …; pixelFill(shape, …);
  # pixelOutline(shape, …)`), or the line says iOS strokes that Shape padded (`// iOS pads it`).
  while IFS=: read -r n line; do
    case "$line" in *"// iOS pads it"*) continue;; esac
    name=$(sed -nE 's/.*pixelOutline\(([A-Za-z_][A-Za-z0-9_]*)[[:space:]]*,.*/\1/p' <<< "$line")
    if [ -z "$name" ] || ! grep -qE "pixelFill\($name[[:space:]]*," "$f"; then
      echo "e: $f:$n: UX lint: an outline strokes the fill's own path (a named shape given to pixelFill too), never one recomputed for it; iOS's padded strokes say \`// iOS pads it\`"; fail=1
    fi
  done < <(grep -nE 'pixelOutline\(' "$f" | grep -vE '^[0-9]+:\s*(//|\*|/\*)' | grep -v 'fun DrawScope.pixelOutline')
  check "$f" 'RoundedCornerShape|CircleShape|drawCircle|\.blur\(' "no curves, no blur: every corner is notched (STYLE.md: Shapes)" || fail=1
  check "$f" 'Icons\.|material\.icons|painterResource\(android\.R' "no system icons: draw it on the 12x12 sheet" || fail=1
  # Work that must outlive the screen (iOS's `Task { }` from a button) never runs in a composable's
  # scope, which dies with the view: the private download died that way on the studio's Pixel (27 Nov 2026).
  # Only scopes this file remembers (`val x = rememberCoroutineScope()`): a process-wide object's own
  # scope (Library's, DevLaunch's) is the twin of Task { } there and is fine.
  # (The launch's line and the three after it, so a block written over several lines is read too.)
  hits=$(awk -v F="$f" '
    { line[NR] = $0
      if (match($0, /val [A-Za-z_]+ = (androidx\.compose\.runtime\.)?rememberCoroutineScope\(\)/)) {
        d = substr($0, RSTART + 4); sub(/ .*/, "", d); remembered[d] = 1
      } }
    END {
      for (i = 1; i <= NR; i++) {
        hit = 0
        for (n in remembered) { re = "(^|[^A-Za-z_.])" n "\\.launch"; if (line[i] ~ re) hit = 1 }
        if (!hit || line[i] ~ /^[ \t]*\/\//) continue
        s = line[i] " " line[i+1] " " line[i+2] " " line[i+3]
        if (s ~ /(Installer|Upgrades|GOGAccount|gog|mt32|MT32|MT32Harvest|Addons|Extras|FolderCheck|Feed|Plus|ReviewAsk|OldSaves|Downloader|Downloads)\.[a-zA-Z]+\(/ ||
            s ~ /(resetToFreshInstall|resetProgress|startNewGame|p\.buy|p\.restore)\(/)
          print F ":" i ": " line[i]
      }
    }' "$f")
  if [ -n "$hits" ]; then
    echo "$hits"; echo "  -> work that outlives the screen goes in AppWork.launch(\"what\") { }, never a composable's scope"; fail=1
  fi
done < <(find "$src" -name '*.kt')

# A row you tap wears tapRow() (STYLE.md, "Rows you tap"; iOS's uxlint: `.touchable()` after a Spacer):
# the whole row and at least TAP_ROW_LEAST (48 dp) tall. A `clickable` with a row's PixelSpacer() in the
# five lines after it, and no tapRow() in its chain (its line or the two after), is such a row. Only catches the row written in place,
# not a label drawn by another composable, so a new row composable wears tapRow() from the start.
while IFS= read -r f; do
  hits=$(awk -v F="$f" '
    /^[ \t]*(\/\/|\*)/ { next }
    /\.clickable/ && !/tapRow.s one exception/ { c = NR }
    /tapRow\(\)/ && c && NR - c <= 2 { c = 0 }
    /PixelSpacer\(\)/ && c && NR - c <= 5 { print "e: " F ":" c ": UX lint: a row you tap wears .tapRow(): the whole row, at least 48 dp (STYLE.md: Rows you tap)"; c = 0 }' "$f")
  if [ -n "$hits" ]; then echo "$hits"; fail=1; fi
done < <(find "$src" -name '*.kt')

# A setting iOS makes once for the app (its audio session) is made once on Android: the volume
# buttons' stream in Sfx.volumeKeys, which every Activity calls (recce 12 Dec 2026, A4: the line
# and its comment stood in two Activities).
while IFS= read -r f; do
  [ "$f" = "$src/services/Sfx.kt" ] && continue
  check "$f" 'volumeControlStream[[:space:]]*=' "the volume buttons' stream is set in one place: call Sfx.volumeKeys(this)" || fail=1
done < <(find "$src" -name '*.kt')

# One close (STYLE.md, "One close"; 1.6.9): a box you opened closes by its ✕ (PixelDialog `close`,
# CloseButton), which also gives the dim its tap; the Overlay takes no dismiss of its own, and no footer
# button only closes (the 1.6.9 sync found eleven: Close, Done, Never mind, Later, Back to the game).
while IFS= read -r f; do
  check "$f" 'Overlay\(dismiss|PixelButton\("(Close|Done)"|PixelButton\([A-Za-z]+Words\.(CLOSE|DONE)\b' "a box closes by its ✕: PixelDialog(close = …) or CloseButton, never a dismiss on the Overlay or a footer button that only closes" || fail=1
done < <(find "$src" -name '*.kt')

# Over a game the keyboard is ours (docs/DESIGN.md, "Typing into a game", rule 2): nothing in the
# play screen or the type box may be a text field or ask for the system keyboard.
while IFS= read -r f; do
  check "$f" 'TextField|LocalSoftwareKeyboardController|InputMethodManager|rememberTextFieldState' "the system keyboard never appears over a game: the type box draws its own field and keys (components/TypeBox.kt)" || fail=1
done < <(find "$src/play" -name '*.kt'; echo "$src/components/TypeBox.kt")

# A shape that follows the screen's corners follows its real outline (Display.getShape(), API 34+),
# the reported radius only as the fallback beneath: a Pixel's corner is no circle, and the radius's
# circle sat off the glass along the whole curve (the studio's Pixel, 27 Nov 2026; Twin's corner row).
while IFS= read -r f; do
  if ! grep -E '\.shape\??\.path|getShape\(\)' "$f" | grep -qvE '^\s*(//|\*|/\*)'; then
    echo "e: $f: UX lint: getRoundedCorner alone draws a circle; read the display's outline (display.shape, GlassCorner.of) and keep the radius for below API 34"; fail=1
  fi
done < <(grep -rlE 'getRoundedCorner\(' "$src" --include='*.kt')

# A class's `init` comes after every property it could reach. Kotlin gives properties their values
# in the order they are written, and an `init` block takes its turn among them: a method it calls
# finds every property written below it still null. Swift has no such order (every stored property
# has its value before an init's body runs), so the iOS code shows nothing of it. Library's `init`
# scanned the folders above its own caches: a launch that found a game's folder the record didn't
# have (or had under another name: every folder two games shared, once the scan mended them)
# crashed before the first screen, and at every launch after (found 29 Nov 2026, before it shipped).
while IFS= read -r f; do
  hits=$(awk -v F="$f" '
    /^    init([ ]*)\{/ { at = NR; next }
    /^}/ { at = 0 }
    at && /^    (private |internal |protected )?(lateinit )?(val|var) [A-Za-z_]+[^(]*=/ && !/get\(\)/ && !/const / {
      print "e: " F ":" NR ": UX lint: a property with a value below this class\x27s init (line " at "): put the init block last, so nothing it calls finds this null"
    }' "$f")
  if [ -n "$hits" ]; then echo "$hits"; fail=1; fi
done < <(find "$src" ../android/engine/src/main -name '*.kt' 2>/dev/null)
# The Storage Access Framework only through services/Saf.kt (Twin's rule, 27 Dec 2026): every read of
# a picked file or folder is a binder call to its provider, and on the main thread a slow one (a card,
# a cloud drive) is an ANR: Play's 1.47% in Saf.size and FolderCheck, 1.5.0–1.9.1. Saf's doors refuse
# the main thread (Saf.offMain: a debug build stops), so nothing else may open a door of its own.
while IFS= read -r f; do
  [ "$f" = "$src/services/Saf.kt" ] && continue
  check "$f" 'DocumentFile\.from|contentResolver\.(query|openInputStream|openOutputStream|openFileDescriptor|openAssetFileDescriptor)|DocumentsContract\.(buildChildDocumentsUri|deleteDocument|renameDocument)' "SAF goes through services/Saf.kt, whose doors refuse the main thread (Saf.offMain): a provider's answer on the main thread is an ANR" || fail=1
  # A DocumentFile's members are provider queries too (the recce, 28 Dec 2026): in a file that holds
  # DocumentFiles, a listing, a size, a date, a kind or a delete goes through Saf's doors (kids, length,
  # modified, isFolder, files, delete). Such a file keeps java.io.File's same-named calls out of it.
  if grep -q '^import androidx.documentfile.provider.DocumentFile' "$f"; then
    check "$f" '\.(listFiles|length|lastModified|delete)\(\)|\.isDirectory\b' "a DocumentFile's member is a provider query: Saf.kids / length / modified / delete / isFolder, which refuse the main thread" || fail=1
  fi
  # A catch round a Saf call swallows its main-thread guard (a debug build no longer stops): Saf's own
  # doors that may fail say so themselves (bytesOrNull, delete).
  check "$f" 'runCatching[^}]*Saf\.' "runCatching round a Saf call swallows Saf.offMain's guard: use the door that answers null or false (Saf.bytesOrNull, Saf.delete)" || fail=1
done < <(find "$src" -name '*.kt')
# The game's surface never inside a graphics layer (Twin's surface row, 28 Dec 2026): a shadow, alpha,
# clip or transform on a box round EngineSurface puts the SurfaceView in that layer, and the system moves
# the surface from the layer's drawing on its render thread, where Android 17 crashed (Play, Dec 2026:
# libhwui RenderNode::prepareTreeImpl, DamageAccumulator). The glow is a box of its own behind it.
while IFS= read -r f; do
  hits=$(awk -v F="$f" '
    { line = $0; sub(/\/\/.*/, "", line)
      if (line ~ /EngineSurface\(/) for (i = 1; i <= depth; i++) if (open[i] ~ /pixelGlow|\.shadow\(|graphicsLayer|\.alpha\(|\.clip\(|\.clipToBounds|\.rotate\(|\.scale\(|\.blur\(/)
        print "e: " F ":" NR ": UX lint: the game\x27s surface inside a layer (line " at[i] "): give the glow, alpha or clip a box of its own, never one round EngineSurface"
      n = gsub(/\{/, "{", line); c = gsub(/\}/, "}", line)
      for (k = 0; k < n - c; k++) { depth++; open[depth] = line; at[depth] = NR }
      for (k = 0; k < c - n; k++) if (depth > 0) depth--
    }' "$f")
  if [ -n "$hits" ]; then echo "$hits"; fail=1; fi
done < <(grep -rlE 'EngineSurface\(' "$src" --include='*.kt')
# Its buffer is set only when it changes (GameSurfaceView.buffer): each setFixedSize asks for a new layout
# of the surface, and play recomposes often.
check ../android/engine/src/main/kotlin/app/apexx/pointyclicky/engine/GameSurfaceView.kt '^\s*(AndroidView|.*update = \{).*setFixedSize|setSizeFromLayout\(\).*update' "the surface's size only through GameSurfaceView.buffer, which skips an unchanged size" || fail=1
if grep -rnE 'setFixedSize\(|setSizeFromLayout\(' "$src" ../android/engine/src/main --include='*.kt' | grep -v 'engine/GameSurfaceView.kt' | grep -q .; then
  echo "e: setFixedSize outside GameSurfaceView.buffer: UX lint: the surface's size only through GameSurfaceView.buffer, which skips an unchanged size"; fail=1
fi
# A surface going waits for the engine to let go of it (android_ScummVM.java.patch, Twin's surface row):
# ScummVM's Java glue is copied in by tools/build-scummvmkit-android.sh, so a kit built without the
# patch would bring back a surfaceDestroyed that returns while the engine still draws into it.
j=../android/engine/src/main/java/org/scummvm/scummvm/ScummVM.java
for need in 'LET_GO_WAIT_MS' 'letGoOfTheScreen\(\);' '_window_holder == holder'; do
  grep -qE "$need" "$j" || { echo "e: $j: UX lint: surfaceDestroyed must wait for the engine to let go of the surface (android_ScummVM.java.patch): no $need"; fail=1; }
done
# The TV receiver (android/tv, PointyClickyTV's twin) under the same law: only its design/ touches the
# pixel, draws shapes, picks colours or sizes type; its screens lay out through TVStyle's grid words
# (u, at, grid, PixelLine, TVRow, TVColumn, tvPanel). No curves, blur or system icons anywhere.
tvsrc=tv/src/main/kotlin/app/apexx/pointyclicky/tv
while IFS= read -r f; do
  check "$f" 'LocalPx|\bpx \*|\* px\b|\bpx\)|\bpx,' "the pixel belongs to design/; use the grid words (u, at, grid)" || fail=1
  check "$f" '[0-9]\.(dp|sp)\b|\.toDp\(|\.toPx\(' "a length in dp or sp; use the grid words (u, at, grid)" || fail=1
  check "$f" '(^|[^A-Za-z.])(Row|Column)\s*\(' "a plain Row/Column has no grid spacing; use TVRow / TVColumn" || fail=1
  check "$f" '(^|[^A-Za-z])Spacer\(' "a gap is the stack's, in UI pixels (TVRow, TVColumn)" || fail=1
  check "$f" 'RectangleShape|RoundedCornerShape|CircleShape|drawRect|drawCircle|Canvas\(|\.blur\(|\.shadow\(|\.border\(|\.background\(' "shapes and fills are drawn in design/ (tvPanel, tvTag, inkFill)" || fail=1
  check "$f" '(^|[^A-Za-z])Text\(|BasicText\(|fontSize|FontFamily|MaterialTheme|Icons\.' "type goes through PixelLine" || fail=1
  check "$f" 'Color\(0x|Color\.(Black|White|Gray|Red|Blue|Green|Yellow)|\.copy\(alpha|\.alpha\(' "colour comes from TVStyle; showing and hiding is Modifier.shown" || fail=1
done < <(find "$tvsrc" -name '*.kt' -not -path '*/design/*')
while IFS= read -r f; do
  check "$f" 'RoundedCornerShape|CircleShape|drawCircle|\.blur\(|drawPath\(' "no curves, no blur: every corner is square, every pixel hard (STYLE.md: Shapes)" || fail=1
  check "$f" 'Icons\.|material\.icons|painterResource\(android\.R' "no system icons: draw it as a PixelGlyph" || fail=1
done < <(find "$tvsrc" -name '*.kt')
[ $fail -eq 0 ] && echo "UX lint: clean"
exit $fail
