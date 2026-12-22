#pragma once

#include <jni.h>

#include <string>

namespace optiq {

// Text crosses JNI as UTF-8 bytes: Java's "modified UTF-8" strings would garble emoji and worse.
inline std::string toString(JNIEnv *env, jbyteArray bytes) {
    if (!bytes) return {};
    std::string text(env->GetArrayLength(bytes), '\0');
    env->GetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()), reinterpret_cast<jbyte *>(text.data()));
    return text;
}

inline jbyteArray toBytes(JNIEnv *env, const std::string &text) {
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(text.size()));
    if (bytes) env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte *>(text.data()));
    return bytes;
}

inline void fail(JNIEnv *env, const std::string &message) {
    env->ThrowNew(env->FindClass("java/io/IOException"), message.c_str());
}

}  // namespace optiq
