package com.hinnka.mycamera.phantom;

/** Tracks only the current camera activity, never the history of other apps. */
final class SamsungCameraState {
    private static final String CAMERA = "com.sec.android.app.camera";
    private String activity;
    private boolean visible;

    boolean isVisible() {
        return visible;
    }

    void resumed(String pkg, String name) {
        // Temporary system surfaces can pause the camera without closing it.
        if ("com.android.systemui".equals(pkg)) return;
        visible = CAMERA.equals(pkg);
        activity = visible ? name : null;
    }

    void stopped(String pkg, String name) {
        // A previous camera activity can stop after its replacement resumes.
        if (CAMERA.equals(pkg) && (activity == null || activity.equals(name))) {
            clear();
        }
    }

    void clear() {
        visible = false;
        activity = null;
    }
}
