#include <jni.h>
#include <stddef.h>
#include <sys/types.h>
#include <signal.h>

static void JNICALL hook_sendSignal(JNIEnv *env, jclass clazz, jint pid, jint sig) {
    (void)env;
    (void)clazz;
    if (sig == 9) {
        return;
    }
    kill((pid_t)pid, (int)sig);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK || env == NULL) {
        return JNI_ERR;
    }
    jclass cls = (*env)->FindClass(env, "android/os/Process");
    if (cls != NULL) {
        static const JNINativeMethod methods[] = {
            {"sendSignal", "(II)V", (void *)hook_sendSignal},
        };
        (*env)->RegisterNatives(env, cls, methods, 1);
    }
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
    return JNI_VERSION_1_6;
}
