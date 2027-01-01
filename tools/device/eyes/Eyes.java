package com.mundymorning.eyes;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Rect;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;

/**
 * Looks at the screen and touches it for tools/device/walk.py. Android's own "uiautomator dump" waits until nothing on the screen
 * changes, which never happens while a cursor blinks; this one just looks. It is a tool for the test phone and no part of Touch Recipe.
 */
public class Eyes extends Instrumentation {
    private UiAutomation ui;

    @Override public void onCreate(Bundle b) { super.onCreate(b); start(); }

    @Override public void onStart() {
        ui = getUiAutomation();
        AccessibilityServiceInfo info = ui.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        ui.setServiceInfo(info);
        try (LocalServerSocket server = new LocalServerSocket("eyes")) {
            while (true) {
                try (LocalSocket s = server.accept()) {
                    String line = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8")).readLine();
                    OutputStream out = s.getOutputStream();
                    String answer;
                    try { answer = line == null ? "" : answer(line); } catch (Throwable t) { answer = "ERROR " + t; }
                    out.write(answer.getBytes("UTF-8")); out.flush();
                    if ("quit".equals(line)) break;
                }
            }
        } catch (Exception e) { android.util.Log.e("EYES", "stopped", e); }
        finish(0, new Bundle());
    }

    private String answer(String line) throws Exception {
        String[] a = line.split(" ", 2); String[] n = a.length > 1 ? a[1].split(" ") : new String[0];
        switch (a[0]) {
            case "look": return look();
            case "tap": swipe(f(n[0]), f(n[1]), f(n[0]), f(n[1]), 60); return "ok";
            case "twice": twice(f(n[0]), f(n[1])); return "ok";
            case "onward": onward(f(n[0]), f(n[1])); return "ok";
            case "press": return press((int) f(n[0]), (int) f(n[1]));
            case "swipe": swipe(f(n[0]), f(n[1]), f(n[2]), f(n[3]), Integer.parseInt(n[4])); return "ok";
            case "key": key(Integer.parseInt(n[0])); return "ok";
            case "type": type(a[1]); return "ok";
            case "put": return put(a[1]);
            case "copy": copy(a[1]); return "ok";
            case "quit": return "ok";
            default: return "ERROR what?";
        }
    }

    private static float f(String s) { return Float.parseFloat(s); }

    private boolean clean;
    /** Nodes are remembered between looks; every look here starts from nothing. The way to forget them has another name on Android 13 than before and after. */
    private void fresh() {
        clean = true;
        try { UiAutomation.class.getMethod("clearCache").invoke(ui); return; } catch (Throwable ignored) { }
        try {
            Class<?> c = Class.forName("android.view.accessibility.AccessibilityInteractionClient"); Object o = c.getMethod("getInstance").invoke(null);
            try { c.getMethod("clearCache").invoke(o); } catch (NoSuchMethodException e) { c.getMethod("clearCache", int.class).invoke(o, UiAutomation.class.getMethod("getConnectionId").invoke(ui)); }
            return;
        } catch (Throwable t) { android.util.Log.w("EYES", "asking for every node anew", t); }
        clean = false;
    }

    private String look() {
        fresh();
        StringBuilder b = new StringBuilder("<hierarchy>\n");
        for (AccessibilityWindowInfo w : ui.getWindows()) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root != null) node(root, b, 0, false);
        }
        return b.append("</hierarchy>").toString();
    }

    private void node(AccessibilityNodeInfo n, StringBuilder b, int depth, boolean above) {
        if (depth > 90 || !clean && !n.refresh()) return;
        boolean bar = above || "pinned-bar".equals(n.getViewIdResourceName());   // the bar at the bottom edge, and everything on it
        if (n.isVisibleToUser()) {
            Rect r = new Rect(); n.getBoundsInScreen(r);
            b.append("<node");
            put(b, "text", n.getText()); put(b, "content-desc", n.getContentDescription()); put(b, "resource-id", n.getViewIdResourceName());
            put(b, "class", n.getClassName()); put(b, "package", n.getPackageName());
            put(b, "checked", "" + n.isChecked()); put(b, "clickable", "" + n.isClickable()); put(b, "enabled", "" + n.isEnabled()); put(b, "focused", "" + n.isFocused()); put(b, "selected", "" + n.isSelected());
            if (bar) put(b, "bar", "true");
            put(b, "bounds", "[" + r.left + "," + r.top + "][" + r.right + "," + r.bottom + "]");
            b.append(" />\n");
        }
        for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo c = n.getChild(i); if (c != null) node(c, b, depth + 1, bar); }
    }

    private static void put(StringBuilder b, String k, CharSequence v) {
        b.append(' ').append(k).append("=\"");
        if (v != null) for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            switch (c) { case '&': b.append("&amp;"); break; case '<': b.append("&lt;"); break; case '>': b.append("&gt;"); break; case '"': b.append("&quot;"); break; case '\n': b.append("&#10;"); break; default: if (c >= ' ') b.append(c); }
        }
        b.append('"');
    }

    /** What a screen reader does: presses the innermost thing at this place that can be pressed. */
    private String press(int x, int y) {
        fresh(); best = null; bestSize = Long.MAX_VALUE;
        for (AccessibilityWindowInfo w : ui.getWindows()) { AccessibilityNodeInfo root = w.getRoot(); if (root != null) pressable(root, x, y, 0); }
        return best != null && best.performAction(AccessibilityNodeInfo.ACTION_CLICK) ? "ok" : "ERROR nothing to press at " + x + "," + y;
    }
    private AccessibilityNodeInfo best;
    private long bestSize;

    private void pressable(AccessibilityNodeInfo n, int x, int y, int depth) {
        if (depth > 90 || !clean && !n.refresh()) return;
        Rect r = new Rect(); n.getBoundsInScreen(r); long size = (long) r.width() * r.height();
        if (n.isVisibleToUser() && r.contains(x, y) && size < bestSize && n.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)) { best = n; bestSize = size; }
        for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo c = n.getChild(i); if (c != null) pressable(c, x, y, depth + 1); }
    }

    /** A finger: Android's own file picker takes no notice of a touch that does not say what touched the screen. */
    private void touch(int action, long down, float x, float y) { touch(action, down, SystemClock.uptimeMillis(), x, y); }
    private void touch(int action, long down, long at, float x, float y) {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties(); p.id = 0; p.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords(); c.x = x; c.y = y; c.pressure = 1; c.size = 1;
        MotionEvent e = MotionEvent.obtain(down, at, action, 1, new MotionEvent.PointerProperties[] { p }, new MotionEvent.PointerCoords[] { c }, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        ui.injectInputEvent(e, true); e.recycle();
    }

    /** Two taps of one finger, 150 milliseconds apart, also where the app takes longer than that to answer the first: a real finger does not wait for it. */
    private void twice(float x, float y) {
        long first = SystemClock.uptimeMillis();
        for (int ms : new int[]{0, 50, 150, 200}) {
            until(first + ms); boolean comes = ms % 150 == 0; touch(comes ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP, first + (comes ? ms : ms - 50), first + ms, x, y);
        }
    }

    /** A tap, and from the same place a swipe upwards: somebody who knows the page does not wait for it. */
    private void onward(float x, float y) {
        long first = SystemClock.uptimeMillis(), second = first + 150; touch(MotionEvent.ACTION_DOWN, first, first, x, y); until(first + 50); touch(MotionEvent.ACTION_UP, first, first + 50, x, y);
        until(second); touch(MotionEvent.ACTION_DOWN, second, second, x, y);
        for (int i = 1; i <= 15; i++) { until(second + 16 * i); touch(MotionEvent.ACTION_MOVE, second, second + 16 * i, x, Math.max(y - 30 * i, 5)); }
        until(second + 256); touch(MotionEvent.ACTION_UP, second, second + 256, x, Math.max(y - 450, 5));
    }

    private static void until(long when) { long early = when - SystemClock.uptimeMillis(); if (early > 0) SystemClock.sleep(early); }

    private void swipe(float x1, float y1, float x2, float y2, int ms) {
        long down = SystemClock.uptimeMillis(); touch(MotionEvent.ACTION_DOWN, down, x1, y1);
        int steps = Math.max(1, ms / 16);
        for (int i = 1; i <= steps; i++) {
            long due = down + (long) ms * i / steps, now = SystemClock.uptimeMillis();
            if (due > now) SystemClock.sleep(due - now);
            if (x1 != x2 || y1 != y2) touch(MotionEvent.ACTION_MOVE, down, x1 + (x2 - x1) * i / steps, y1 + (y2 - y1) * i / steps);
        }
        touch(MotionEvent.ACTION_UP, down, x2, y2);
    }

    private void key(int code) {
        long now = SystemClock.uptimeMillis();
        ui.injectInputEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0), true);
        ui.injectInputEvent(new KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0), true);
    }

    /** Writes into the field that is being written in, at once and without the keyboard. */
    private String put(String words) {
        fresh();
        for (AccessibilityWindowInfo w : ui.getWindows()) {
            AccessibilityNodeInfo root = w.getRoot(), n = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (n == null || !n.isEditable()) continue;
            Bundle b = new Bundle(); b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, words);
            return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b) ? "ok" : "ERROR the field does not take it";
        }
        return "ERROR no field is being written in";
    }

    /** What "Copy link" in another app does. */
    private void copy(final String words) {
        runOnMainSync(new Runnable() { @Override public void run() { getContext().getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("link", words)); } });
    }

    private void type(String words) {
        KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(words.toCharArray());
        if (events == null) throw new IllegalArgumentException("no keys for: " + words);
        for (KeyEvent e : events) ui.injectInputEvent(KeyEvent.changeTimeRepeat(e, SystemClock.uptimeMillis(), 0), true);
    }
}
