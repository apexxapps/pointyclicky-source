# The engines in the library, one list for both platforms: sourced by build-lib.sh
# (iOS) and build-lib-android.sh (Android).
#
# scumm pulls in scumm_7_8 (The Dig, COMI); he needs bink and is dropped.
# agos pulls in agos2 (Simon 2), which needs --enable-highres.
# Exactly the engines behind content/master.csv (8 Nov 2026), plus the
# sub-engines its games need, named explicitly: --disable-all-engines turns
# sub-engines off and enabling a parent does NOT bring them back, so without
# scumm_7_8 there is no Full Throttle, Dig or Curse, without agos2 no Feeble
# Files, without mystme (needs libjpeg) no Myst Masterpiece. build-lib.sh
# checks them below. Sub-engines no listed game uses are switched off.
# 10 Nov 2026: bladerunner (2D, 16-bit), grim and stark (3D, OpenGL ES 2
# shaders / TinyGL; stark also needs FreeType and bink) for Blade Runner, Grim
# Fandango and The Longest Journey. grim's monkey4 (Escape from Monkey Island)
# is off.
# 4 Dec 2026: lure for Lure of the Temptress, the third free game (lure.dat in
# ScummVMKit/data).
# 13 Dec 2026: toon for Toonstruck (Project Excellence; its fixes are the
# toon_*.patch files).
# 27 Dec 2026: asylum for Sanitarium (docs/excellent/sanitarium.md).
# 28 Dec 2026: lastexpress for The Last Express (docs/excellent/lastexpress.md).
ENGINES=${ENGINES:-sky,scumm,scumm_7_8,agos,agos2,tinsel,queen,drascula,dreamweb,sword1,sword2,sci,sci32,gob,kyra,mohawk,myst,mystme,cruise,tucker,saga,tony,groovie,bladerunner,grim,stark,lure,toon,asylum,lastexpress}
UNUSED=riven,cstime,lol,eob,ihnm,groovie2,monkey4
