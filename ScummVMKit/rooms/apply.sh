#!/bin/sh
# PointyClicky: install the per-engine current-room probes into a ScummVM tree.
#
#   ScummVMKit/rooms/apply.sh /path/to/scummvm
#
# For each rooms/<engine>/ folder:
#   - copies pt_room.cpp to <scummvm>/engines/<engine>/pt_room.cpp
#   - adds module.mk.line to engines/<engine>/module.mk, just before
#     "include $(srcdir)/rules.mk" (rules.mk snapshots MODULE_OBJS when it is
#     included, so the line must come before it), unless already there
#   - applies header.diff with git apply, unless it is already applied
# and takes out the adapters that were retired (RETIRED below) from a tree an
# earlier run installed them into, so the next library leaves them behind.
# Safe to run twice.
set -eu

SRC=${1:?usage: apply.sh <scummvm source dir>}
[ -d "$SRC/engines" ] || { echo "apply.sh: $SRC has no engines/ folder" >&2; exit 1; }
SRC=$(cd "$SRC" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)

# stark: the bridge reads The Longest Journey's room from PTStarkProbe::room() (15 Nov 2026).
RETIRED="stark"
for eng in $RETIRED; do
	dest="$SRC/engines/$eng"
	[ -f "$dest/pt_room.cpp" ] || continue
	rm -f "$dest/pt_room.cpp"
	grep -vxF 'MODULE_OBJS += pt_room.o' "$dest/module.mk" > "$dest/module.mk.pt_tmp" || true
	mv "$dest/module.mk.pt_tmp" "$dest/module.mk"
	echo "retired $eng"
done

for dir in "$HERE"/*/; do
	dir=${dir%/}
	eng=$(basename "$dir")
	[ -f "$dir/pt_room.cpp" ] || continue
	dest="$SRC/engines/$eng"
	if [ ! -d "$dest" ]; then
		echo "skip $eng: no $dest"
		continue
	fi

	cp "$dir/pt_room.cpp" "$dest/pt_room.cpp"

	mk="$dest/module.mk"
	line=$(cat "$dir/module.mk.line")
	if ! grep -qF "$line" "$mk"; then
		awk -v add="$line" '
			!added && /^include \$\(srcdir\)\/rules\.mk/ { print add; print ""; added = 1 }
			{ print }
			END { if (!added) exit 3 }
		' "$mk" > "$mk.pt_tmp" || { rm -f "$mk.pt_tmp"; echo "apply.sh: no rules.mk include in $mk" >&2; exit 1; }
		mv "$mk.pt_tmp" "$mk"
	fi

	if [ -f "$dir/header.diff" ]; then
		if (cd "$SRC" && git apply --reverse --check "$dir/header.diff") >/dev/null 2>&1; then
			: # already applied
		else
			(cd "$SRC" && git apply "$dir/header.diff")
		fi
	fi
	echo "ok $eng"
done
