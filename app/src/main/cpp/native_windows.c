// Milou r: a Surface's native window, taken and given back by Retro Store's 3D screens
// (store/stage3d/NativeWindows.kt). Filament 1.75.1 takes one itself in Engine.createSwapChain(Surface) and never
// gives it back; see WindowSwapChain.kt.

#include <stdint.h>

#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <jni.h>

// The Surface's ANativeWindow with one more reference on it (0 for a released Surface): pair it with nRelease.
JNIEXPORT jlong JNICALL
Java_com_santiifm_milou_store_stage3d_NativeWindows_nAcquire(JNIEnv *env, jclass clazz, jobject surface) {
    (void) clazz;
    return (jlong) (intptr_t) ANativeWindow_fromSurface(env, surface);
}

JNIEXPORT void JNICALL
Java_com_santiifm_milou_store_stage3d_NativeWindows_nRelease(JNIEnv *env, jclass clazz, jlong window) {
    (void) env;
    (void) clazz;
    if (window != 0) ANativeWindow_release((ANativeWindow *) (intptr_t) window);
}

// Filament's com.google.android.filament.NativeSurface, which NativeWindows uses to hand Filament a raw window: its
// Java class ships in the Android AAR, but its two natives are only in Filament's desktop builds, so its constructor
// throws UnsatisfiedLinkError on Android. These are what Filament's Android code would do (no native surface: 0, and
// nothing to destroy). The VM finds them here because this library is loaded by the same class loader.
JNIEXPORT jlong JNICALL
Java_com_google_android_filament_NativeSurface_nCreateSurface(JNIEnv *env, jclass clazz, jint width, jint height) {
    (void) env;
    (void) clazz;
    (void) width;
    (void) height;
    return 0;
}

JNIEXPORT void JNICALL
Java_com_google_android_filament_NativeSurface_nDestroySurface(JNIEnv *env, jclass clazz, jlong surface) {
    (void) env;
    (void) clazz;
    (void) surface;
}
