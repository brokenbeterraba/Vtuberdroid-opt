#include <jni.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <cstdint>

extern "C" {
void vtuber_engine_run(ANativeWindow* window, const char* model_path,
                       std::uint32_t width, std::uint32_t height);
void vtuber_engine_stop();
void vtuber_engine_resize(std::uint32_t width, std::uint32_t height);
void vtuber_engine_set_lip_sync(float level);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeRun(
    JNIEnv* env, jobject /* thiz */, jobject surface, jstring model_path,
    jint width, jint height) {
    if (surface == nullptr || model_path == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, "VtuberDroid", "nativeRun received a null argument");
        return;
    }

    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, "VtuberDroid", "ANativeWindow_fromSurface failed");
        return;
    }

    const char* path = env->GetStringUTFChars(model_path, nullptr);
    if (path == nullptr) {
        ANativeWindow_release(window);
        return;
    }

    vtuber_engine_run(window, path,
                      static_cast<std::uint32_t>(width > 0 ? width : 1),
                      static_cast<std::uint32_t>(height > 0 ? height : 1));

    env->ReleaseStringUTFChars(model_path, path);
    ANativeWindow_release(window);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeStop(
    JNIEnv* /* env */, jobject /* thiz */) {
    vtuber_engine_stop();
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeResize(
    JNIEnv* /* env */, jobject /* thiz */, jint width, jint height) {
    vtuber_engine_resize(
        static_cast<std::uint32_t>(width > 0 ? width : 1),
        static_cast<std::uint32_t>(height > 0 ? height : 1));
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetLipSync(
    JNIEnv* /* env */, jobject /* thiz */, jfloat level) {
    vtuber_engine_set_lip_sync(level);
}
