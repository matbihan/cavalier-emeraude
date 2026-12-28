// Liaison JNI au-dessus du pont partagé avec iOS (bridge.cpp : sf_start, sf_send, sf_read_line).

#include <jni.h>
#include <cstdlib>

#include "CStockfish.h"

extern "C" {

JNIEXPORT void JNICALL
Java_fr_matthieu_1lebihan_echecs_engine_NativeBridge_start(JNIEnv*, jobject) {
    sf_start();
}

JNIEXPORT void JNICALL
Java_fr_matthieu_1lebihan_echecs_engine_NativeBridge_send(JNIEnv* env, jobject, jstring line) {
    const char* chars = env->GetStringUTFChars(line, nullptr);
    if (chars == nullptr)
        return;
    sf_send(chars);
    env->ReleaseStringUTFChars(line, chars);
}

JNIEXPORT jstring JNICALL
Java_fr_matthieu_1lebihan_echecs_engine_NativeBridge_readLine(JNIEnv* env, jobject) {
    char* line = sf_read_line();
    if (line == nullptr)
        return nullptr;
    jstring result = env->NewStringUTF(line);
    free(line);
    return result;
}

}  // extern "C"
