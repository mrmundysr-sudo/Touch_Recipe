#!/usr/bin/env python3
"""Gives a checkout of version 1.5.1 the one line that says when a painted page was drawn, so its start can be measured like the new one's. mark151.py <checkout>"""
import sys
path = sys.argv[1] + "/app/src/main/java/com/mundymorning/touchrecipe/ui/art/ArtScreen.kt"; text = open(path).read()
was = "if (clean != null) Image(clean, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)"; assert text.count(was) == 1
mark = 'Canvas(Modifier.fillMaxSize()) { android.util.Log.d("TRSTART", "drawn $pageKey ${android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()}") }'
open(path, "w").write(text.replace(was, "if (clean != null) { Image(clean, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds); " + mark + " }"))
