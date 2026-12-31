#!/bin/zsh
# The UX lint: the design language (docs/STYLE.md) as a build phase.
#
# Only Design/ and Components/ may touch the pixel, draw shapes, pick colours
# or size type. Every other Swift file lays out through the grid words in
# Design/Grid.swift and the components, so a screen cannot drift off the one
# resolution. A hit prints as an Xcode error and fails the build.
#
#   tools/uxlint.sh            # from the repo root or a build phase
set -u
cd "$(dirname "$0")/.."
fail=0
report() { echo "$1: error: UX lint: $2"; fail=1 }

# Screens, play, hints, app: no pixel, no numbers, no system drawing.
screens=$(find PointyClicky -name '*.swift' -not -path '*/Design/*' -not -path '*/Components/*')
for f in ${(f)screens}; do
  grep -nE '\\\.px\b|\bpx \*|\* px\b|\bpx\)|\bpx,|px / ' "$f"           | while IFS=: read -r n _; do report "$f:$n" "the pixel belongs to Design/; use .pad(.x), .pixels(), PixelVStack, PixelSpacer"; done
  grep -nE '\.padding\((\.[a-z]+, )?[0-9]'    "$f"                       | while IFS=: read -r n _; do report "$f:$n" "padding in points; use .pad(.space)"; done
  grep -nE '\.(frame|offset)\([^)]*[0-9]'     "$f" | grep -v 'maxWidth: \.infinity\|maxHeight: \.infinity' | while IFS=: read -r n _; do report "$f:$n" "a frame in points; use .pixels(width:height:)"; done
  grep -nE '(^|[^A-Za-z])(V|H)Stack[ (]' "$f"                            | while IFS=: read -r n _; do report "$f:$n" "a plain stack has system spacing; use PixelVStack / PixelHStack"; done
  grep -nE 'LazyVGrid|GridItem\(' "$f"                                    | while IFS=: read -r n _; do report "$f:$n" "use PixelColumns for a grid"; done
  grep -nE 'Spacer\(minLength' "$f"                                      | while IFS=: read -r n _; do report "$f:$n" "use PixelSpacer(.space)"; done
  grep -nE 'Rectangle\(\)|Circle\(\)|Capsule\(\)|RoundedRectangle|cornerRadius|\.blur\(|\.shadow\(' "$f" | while IFS=: read -r n _; do report "$f:$n" "shapes are drawn in Design/ and Components/ (PixelRule, NotchedRect)"; done
  grep -nE 'Image\(systemName|\.font\(|Font\.|\bText\("' "$f"            | while IFS=: read -r n _; do report "$f:$n" "type goes through PixelText; icons through PixelIcon"; done
  grep -nE 'Palette\.|Color\(hex|Color\.(black|white|gray|red|blue|green|yellow|orange)|\.opacity\(' "$f" | while IFS=: read -r n _; do report "$f:$n" "colour comes from theme.; dimming is Overlay or theme.shroud"; done
done

# Components draw at the pixel, but every length has a name: a Space token
# or the component's own named size, never a bare number times the pixel.
for f in $(find PointyClicky/Components -name '*.swift'); do
  grep -nE '\bpx \* \(?[0-9]|[0-9]+ \* px\b' "$f" | while IFS=: read -r n _; do report "$f:$n" "name it: px * Space.x, or a named size on the component"; done
done

# Nowhere at all: curves and blur, the palette outside its definition. The one
# exception: the tray traces the glass's continuous corner to step its stair
# (GlassCorner), never drawing it; its line says so, and only there.
glass='// the glass, traced: never drawn'
for f in $(find PointyClicky -name '*.swift'); do
  [ "$f" = PointyClicky/Components/PixelTabBar.swift ] || grep -nF "$glass" "$f" | while IFS=: read -r n _; do report "$f:$n" "only the tray's GlassCorner traces the glass"; done
  grep -nE 'Circle\(\)|Capsule\(\)|RoundedRectangle|cornerRadius|\.blur\(' "$f" | grep -vF "$glass" | while IFS=: read -r n _; do report "$f:$n" "no curves, no blur: every corner is notched (STYLE.md: Shapes)"; done
  grep -nE 'Image\(systemName' "$f"                                            | while IFS=: read -r n _; do report "$f:$n" "no system icons: draw it on the 12x12 sheet"; done
done

# The colour meanings and the two siblings (STYLE.md: "Colour", "Two siblings, three layers"),
# where a rule can be read off the code:
# - a door to something that can't be undone (its trash icon) wears the muted red, `.destructive`;
# - the bright red `.danger` is only the deed inside a ConfirmDialog;
# - a layout asks the window's width (Layout), never which device it is: the exceptions are
#   the shelf's orientation lock, which iOS asks per device (PointyClickyApp.swift), and the TV
#   proof of concept's gate, a feature for iPhones only, not a layout (Play/TVCast.swift, DEBUG).
for f in $(find PointyClicky -name '*.swift'); do
  grep -nE 'PixelButton\(.*icon: "trash"' "$f" | grep -v '\.destructive' | while IFS=: read -r n _; do report "$f:$n" "a destructive door is PixelButtonStyle .destructive, the muted red (STYLE.md: Buttons)"; done
  case "$f" in PointyClicky/Components/PixelWidgets.swift|PointyClicky/Components/PixelButton.swift) ;; *)
    grep -nE 'style: \.danger' "$f" | while IFS=: read -r n _; do report "$f:$n" ".danger is only a ConfirmDialog's deed; a door is .destructive"; done ;;
  esac
  [ "$f" = PointyClicky/App/PointyClickyApp.swift ] || [ "$f" = PointyClicky/Play/TVCast.swift ] || grep -nE 'userInterfaceIdiom' "$f" | while IFS=: read -r n _; do report "$f:$n" "ask the window's width (Layout), never the device: one design, arranged per window"; done
  # Tabs are always PixelTabs; PixelFilter is only for filters (STYLE.md: Tabs).
  grep -nE 'PixelFilter\(.*(\bTab\.|\bPane\.|\$tab\b|\$pane\b)' "$f" | while IFS=: read -r n _; do report "$f:$n" "tabs are always PixelTabs; PixelFilter is only for filters (STYLE.md: Tabs)"; done
  # A row with a Spacer made touchable is a row you tap: .tapRow(), the whole row and 44 points
  # tall (STYLE.md: Rows you tap). Only catches the row written in place, not a label from another view.
  awk '/Spacer\(\)/ { s = NR } /\.touchable\(\)/ && s && NR - s <= 4 && !/tapRow.s one exception/ { print NR }' "$f" | while read -r n; do report "$f:$n" "a row you tap wears .tapRow(): the whole row, at least 44 points (STYLE.md: Rows you tap)"; done
done

# Art is drawn one UI pixel per image pixel, so every file must be the size
# its slot is: covers 56x78, row covers 28x39, icons 12x12 (the brand marks
# are their own size).
size() { sips -g pixelWidth -g pixelHeight "$1" 2>/dev/null | awk '/pixelWidth/{w=$2}/pixelHeight/{h=$2}END{print w"x"h}' }
for f in content/covers/cover-*.png(N) PointyClicky/Resources/Art/cover-*.png; do
  case "$f" in
    *-half.png) want=28x39 ;;
    *)          want=56x78 ;;
  esac
  got=$(size "$f"); [ "$got" = "$want" ] || report "$f:1" "cover is ${got}, the slot is ${want}: re-run tools/boxart/pixelate.sh"
done
for f in PointyClicky/Resources/Art/icon-*.png; do
  case "$f" in *icon-apexx.png) continue ;; esac
  got=$(size "$f"); case "$got" in 12x12|14x14) ;; *) report "$f:1" "icon is ${got}; the sheet is 12x12 (14x14 for the in-play corner buttons)" ;; esac
done

# The gold star's three sizes (tools/art.py): drawn at their size, never scaled.
for pair in small:9x9 regular:19x18 big:37x35; do
  f=PointyClicky/Resources/Art/mark-star-${pair%%:*}.png
  got=$(size "$f"); [ "$got" = "${pair#*:}" ] || report "$f:1" "the ${pair%%:*} star is ${got}; it is drawn at ${pair#*:} (tools/art.py)"
done
# The gold ticket (a game's Hint Pass) and its sparkle's frames, and THE END's stamp, the same way.
for pair in ticket:12x9 sparkle-0:7x7 sparkle-1:7x7 sparkle-2:7x7 the-end:44x11 the-end-twinkle:44x11 the-end-small:22x15 the-end-small-twinkle:22x15; do
  f=PointyClicky/Resources/Art/mark-${pair%%:*}.png
  got=$(size "$f"); [ "$got" = "${pair#*:}" ] || report "$f:1" "mark-${pair%%:*} is ${got}; it is drawn at ${pair#*:} (tools/art.py)"
done

[ $fail -eq 0 ] && echo "UX lint: clean"
exit $fail
