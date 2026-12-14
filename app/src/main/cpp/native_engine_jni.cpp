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
void vtuber_engine_set_lip_sync_active(bool active);
void vtuber_engine_play_expression(const char* path);
void vtuber_engine_play_motion(const char* path);
void vtuber_engine_stop_expressions();
void vtuber_engine_stop_motions();
void vtuber_engine_set_variant(const char* path, bool enabled);
void vtuber_engine_set_part_visibility(const char* part_id, bool visible);
void vtuber_engine_set_cache_directory(const char* path);
void vtuber_engine_set_face_tracking(bool enabled, float yaw, float pitch, float roll,
                                     float left_eye_open, float right_eye_open,
                                     float gaze_x, float gaze_y, float mouth_open,
                                     float mouth_form, float brow_left, float brow_right,
                                     float eye_squint_left, float eye_squint_right,
                                     float cheek_puff, float smoothing);
void vtuber_engine_set_texture_config(std::uint32_t max_texture_side,
                                       std::uint32_t memory_budget_mb,
                                       std::uint32_t render_fps,
                                       std::uint32_t physics_fps);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeRun(
    JNIEnv* env, jobject /* thiz */, jobject surface, jstring model_path,
    jint width, jint height) {
    if (surface == nullptr || model_path == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, "VtuberDroid", "nativeRun received a null argument");
        return;
    }

    __android_log_print(ANDROID_LOG_INFO, "VtuberDroid", "JNI nativeRun entered");
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, "VtuberDroid", "ANativeWindow_fromSurface failed");
        return;
    }

    const char* path = env->GetStringUTFChars(model_path, nullptr);
    if (path == nullptr || env->ExceptionCheck()) {
        __android_log_print(ANDROID_LOG_ERROR, "VtuberDroid", "GetStringUTFChars failed");
        ANativeWindow_release(window);
        return;
    }

    const auto surface_width = ANativeWindow_getWidth(window);
    const auto surface_height = ANativeWindow_getHeight(window);
    __android_log_print(ANDROID_LOG_INFO, "VtuberDroid",
        "Native window: %dx%d; engine request: %dx%d; model=%s",
        surface_width, surface_height, width, height, path);

    vtuber_engine_run(window, path,
                      static_cast<std::uint32_t>(width > 0 ? width : 1),
                      static_cast<std::uint32_t>(height > 0 ? height : 1));

    __android_log_print(ANDROID_LOG_INFO, "VtuberDroid", "Rust engine returned");
    env->ReleaseStringUTFChars(model_path, path);
    ANativeWindow_release(window);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeStop(
    JNIEnv* /* env */, jobject /* thiz */) {
    __android_log_print(ANDROID_LOG_INFO, "VtuberDroid", "JNI nativeStop");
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
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativePlayExpression(
    JNIEnv* env, jobject /* thiz */, jstring path) {
    if (path == nullptr) return;
    const char* value = env->GetStringUTFChars(path, nullptr);
    if (value == nullptr || env->ExceptionCheck()) return;
    vtuber_engine_play_expression(value);
    env->ReleaseStringUTFChars(path, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativePlayMotion(
    JNIEnv* env, jobject /* thiz */, jstring path) {
    if (path == nullptr) return;
    const char* value = env->GetStringUTFChars(path, nullptr);
    if (value == nullptr || env->ExceptionCheck()) return;
    vtuber_engine_play_motion(value);
    env->ReleaseStringUTFChars(path, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeStopExpressions(
    JNIEnv* /* env */, jobject /* thiz */) {
    vtuber_engine_stop_expressions();
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeStopMotions(
    JNIEnv* /* env */, jobject /* thiz */) {
    vtuber_engine_stop_motions();
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetLipSync(
    JNIEnv* /* env */, jobject /* thiz */, jfloat level) {
    vtuber_engine_set_lip_sync(level);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetLipSyncActive(
    JNIEnv* /* env */, jobject /* thiz */, jboolean active) {
    vtuber_engine_set_lip_sync_active(active == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetFaceTracking(
    JNIEnv* /* env */, jobject /* thiz */, jboolean enabled, jfloat yaw, jfloat pitch, jfloat roll,
    jfloat left_eye_open, jfloat right_eye_open, jfloat gaze_x, jfloat gaze_y, jfloat mouth_open,
    jfloat mouth_form, jfloat brow_left, jfloat brow_right,
    jfloat eye_squint_left, jfloat eye_squint_right, jfloat cheek_puff, jfloat smoothing) {
    vtuber_engine_set_face_tracking(enabled == JNI_TRUE, yaw, pitch, roll,
        left_eye_open, right_eye_open, gaze_x, gaze_y, mouth_open,
        mouth_form, brow_left, brow_right, eye_squint_left, eye_squint_right,
        cheek_puff, smoothing);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetVariant(
    JNIEnv* env, jobject /* thiz */, jstring path, jboolean enabled) {
    if (path == nullptr) return;
    const char* value = env->GetStringUTFChars(path, nullptr);
    if (value == nullptr || env->ExceptionCheck()) return;
    vtuber_engine_set_variant(value, enabled == JNI_TRUE);
    env->ReleaseStringUTFChars(path, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetPartVisibility(
    JNIEnv* env, jobject /* thiz */, jstring part_id, jboolean visible) {
    if (part_id == nullptr) return;
    const char* value = env->GetStringUTFChars(part_id, nullptr);
    if (value == nullptr || env->ExceptionCheck()) return;
    vtuber_engine_set_part_visibility(value, visible == JNI_TRUE);
    env->ReleaseStringUTFChars(part_id, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetCacheDirectory(
    JNIEnv* env, jobject /* thiz */, jstring path) {
    if (path == nullptr) return;
    const char* value = env->GetStringUTFChars(path, nullptr);
    if (value == nullptr || env->ExceptionCheck()) return;
    vtuber_engine_set_cache_directory(value);
    env->ReleaseStringUTFChars(path, value);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeSetTextureConfig(
    JNIEnv* /* env */, jobject /* thiz */, jint max_texture_side, jint memory_budget_mb,
    jint render_fps, jint physics_fps) {
    vtuber_engine_set_texture_config(
        static_cast<std::uint32_t>(max_texture_side > 0 ? max_texture_side : 2048),
        static_cast<std::uint32_t>(memory_budget_mb > 0 ? memory_budget_mb : 128),
        static_cast<std::uint32_t>(render_fps > 0 ? render_fps : 30),
        static_cast<std::uint32_t>(physics_fps > 0 ? physics_fps : 30));
}
