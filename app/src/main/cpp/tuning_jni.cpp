#include <jni.h>
#include <cstdint>

extern "C" {
void vtuber_engine_set_state_directory(const char* path);
void vtuber_engine_set_channel_tuning(std::uint32_t channel, float positive_gain,
                                      float negative_gain, float deadzone, bool invert);
void vtuber_engine_set_part_opacity(const char* id, float value, bool enabled);
void vtuber_engine_set_parameter_override(const char* id, float value, bool enabled);
void vtuber_engine_clear_overrides();
}

namespace {

// Releases the UTF-8 copy of a Java string when it goes out of scope.
class Utf8String {
public:
    Utf8String(JNIEnv* env, jstring value)
        : env_(env), value_(value),
          chars_(value != nullptr ? env->GetStringUTFChars(value, nullptr) : nullptr) {}
    ~Utf8String() {
        if (chars_ != nullptr) env_->ReleaseStringUTFChars(value_, chars_);
    }
    Utf8String(const Utf8String&) = delete;
    Utf8String& operator=(const Utf8String&) = delete;
    const char* get() const { return chars_; }

private:
    JNIEnv* env_;
    jstring value_;
    const char* chars_;
};

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_EngineTuning_nativeSetStateDirectory(
    JNIEnv* env, jclass /* clazz */, jstring path) {
    Utf8String value(env, path);
    if (value.get() != nullptr) vtuber_engine_set_state_directory(value.get());
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_EngineTuning_nativeSetChannelTuning(
    JNIEnv* /* env */, jclass /* clazz */, jint channel, jfloat positive_gain,
    jfloat negative_gain, jfloat deadzone, jboolean invert) {
    if (channel < 0) return;
    vtuber_engine_set_channel_tuning(static_cast<std::uint32_t>(channel), positive_gain,
                                     negative_gain, deadzone, invert == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_EngineTuning_nativeSetPartOpacity(
    JNIEnv* env, jclass /* clazz */, jstring id, jfloat value, jboolean enabled) {
    Utf8String text(env, id);
    if (text.get() != nullptr) vtuber_engine_set_part_opacity(text.get(), value, enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_EngineTuning_nativeSetParameterOverride(
    JNIEnv* env, jclass /* clazz */, jstring id, jfloat value, jboolean enabled) {
    Utf8String text(env, id);
    if (text.get() != nullptr) {
        vtuber_engine_set_parameter_override(text.get(), value, enabled == JNI_TRUE);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_brokenbeterraba_vtuberdroidopt_EngineTuning_nativeClearOverrides(
    JNIEnv* /* env */, jclass /* clazz */) {
    vtuber_engine_clear_overrides();
}
