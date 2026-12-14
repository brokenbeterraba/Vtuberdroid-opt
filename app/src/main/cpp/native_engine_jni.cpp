#include <jni.h>
#include <android/native_window_jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <algorithm>
#include <cstddef>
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


// Convert Camera2 YUV_420_888 direct buffers into an ARGB_8888 Bitmap.
// This runs on the serialized camera-copy worker, before MediaPipe inference.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_OverlayService_nativeConvertYuv420ToBitmap(
    JNIEnv* env, jobject /* thiz */,
    jobject y_buffer, jobject u_buffer, jobject v_buffer,
    jint source_width, jint source_height, jint target_width, jint target_height,
    jint y_row_stride, jint y_pixel_stride,
    jint u_row_stride, jint u_pixel_stride, jint v_row_stride, jint v_pixel_stride,
    jint y_position, jint u_position, jint v_position,
    jint y_limit, jint u_limit, jint v_limit, jobject output_bitmap) {
    if (env == nullptr || y_buffer == nullptr || u_buffer == nullptr || v_buffer == nullptr
            || output_bitmap == nullptr || source_width <= 0 || source_height <= 0
            || target_width <= 0 || target_height <= 0
            || y_row_stride <= 0 || y_pixel_stride <= 0
            || u_row_stride <= 0 || u_pixel_stride <= 0
            || v_row_stride <= 0 || v_pixel_stride <= 0
            || y_position < 0 || u_position < 0 || v_position < 0) {
        return JNI_FALSE;
    }

    const auto* y_data = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(y_buffer));
    const auto* u_data = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(u_buffer));
    const auto* v_data = static_cast<const std::uint8_t*>(env->GetDirectBufferAddress(v_buffer));
    const jlong y_capacity = env->GetDirectBufferCapacity(y_buffer);
    const jlong u_capacity = env->GetDirectBufferCapacity(u_buffer);
    const jlong v_capacity = env->GetDirectBufferCapacity(v_buffer);
    if (y_data == nullptr || u_data == nullptr || v_data == nullptr
            || y_capacity < 0 || u_capacity < 0 || v_capacity < 0
            || y_limit < y_position || u_limit < u_position || v_limit < v_position
            || y_limit > y_capacity || u_limit > u_capacity || v_limit > v_capacity) {
        return JNI_FALSE;
    }

    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, output_bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS
            || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
            || info.width != static_cast<std::uint32_t>(target_width)
            || info.height != static_cast<std::uint32_t>(target_height)
            || info.stride < static_cast<std::uint32_t>(target_width) * 4U) {
        return JNI_FALSE;
    }

    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, output_bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS
            || pixels == nullptr) {
        return JNI_FALSE;
    }

    bool valid = true;
    auto* destination = static_cast<std::uint8_t*>(pixels);
    for (jint row = 0; row < target_height && valid; ++row) {
        const std::int64_t source_y = std::min<std::int64_t>(
            source_height - 1, (static_cast<std::int64_t>(row) * source_height) / target_height);
        const std::int64_t y_row = static_cast<std::int64_t>(y_position)
            + source_y * y_row_stride;
        const std::int64_t u_row = static_cast<std::int64_t>(u_position)
            + (source_y >> 1) * u_row_stride;
        const std::int64_t v_row = static_cast<std::int64_t>(v_position)
            + (source_y >> 1) * v_row_stride;
        auto* output_row = destination + static_cast<std::size_t>(row) * info.stride;

        for (jint col = 0; col < target_width; ++col) {
            const std::int64_t source_x = std::min<std::int64_t>(
                source_width - 1, (static_cast<std::int64_t>(col) * source_width) / target_width);
            const std::int64_t yi = y_row + source_x * y_pixel_stride;
            const std::int64_t ui = u_row + (source_x >> 1) * u_pixel_stride;
            const std::int64_t vi = v_row + (source_x >> 1) * v_pixel_stride;
            if (yi < y_position || ui < u_position || vi < v_position
                    || yi >= y_limit || ui >= u_limit || vi >= v_limit) {
                valid = false;
                break;
            }

            const int y = y_data[yi];
            const int u = static_cast<int>(u_data[ui]) - 128;
            const int v = static_cast<int>(v_data[vi]) - 128;
            const int luminance = std::max(0, y - 16);
            const int scaled = 298 * luminance;
            const auto clamp_channel = [](int value) -> std::uint8_t {
                return static_cast<std::uint8_t>(std::max(0, std::min(255, value)));
            };
            const int red = (scaled + 409 * v + 128) >> 8;
            const int green = (scaled - 100 * u - 208 * v + 128) >> 8;
            const int blue = (scaled + 516 * u + 128) >> 8;
            const std::size_t offset = static_cast<std::size_t>(col) * 4U;
            output_row[offset + 0] = clamp_channel(red);
            output_row[offset + 1] = clamp_channel(green);
            output_row[offset + 2] = clamp_channel(blue);
            output_row[offset + 3] = 255U;
        }
    }

    const int unlock_result = AndroidBitmap_unlockPixels(env, output_bitmap);
    return valid && unlock_result == ANDROID_BITMAP_RESULT_SUCCESS ? JNI_TRUE : JNI_FALSE;
}
