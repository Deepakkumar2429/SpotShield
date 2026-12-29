#include <jni.h>
#include <android/log.h>
#include <string>

#define LOG_TAG "SpotShieldNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_spotshield_browser_shields_NativeBrowserBridge_nativeGetEngineInfo(
        JNIEnv* env,
        jobject /* this */) {
    std::string info = "SpotShield-Chromium-Bridge/1.0 (Android WebView + BraveShields)";
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT void JNICALL
Java_com_spotshield_browser_shields_NativeBrowserBridge_nativeLogLifecycleEvent(
        JNIEnv* env,
        jobject /* this */,
        jstring eventName) {
    const char* raw = env->GetStringUTFChars(eventName, nullptr);
    if (raw != nullptr) {
        LOGI("Browser lifecycle: %s", raw);
        env->ReleaseStringUTFChars(eventName, raw);
    }
}

} // extern "C"
