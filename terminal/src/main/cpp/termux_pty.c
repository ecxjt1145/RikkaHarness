// C port of the Termux terminal-emulator JNI shim.
//
// The original file (termux_pty.cpp) used std::vector to build argv/envp.
// This port keeps the exact same behaviour with plain malloc'd arrays so the
// resulting libtermux.so has no libc++ dependency: it only needs libc/liblog.
//
// Keep in sync with com.termux.terminal.JNI.

#define _GNU_SOURCE

#include <jni.h>
#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

#define LOG_TAG "RikkaTermuxJni"

static char *copy_java_string(JNIEnv *env, jstring value) {
    if (value == NULL) return NULL;
    const char *chars = (*env)->GetStringUTFChars(env, value, NULL);
    if (chars == NULL) return NULL;
    char *copy = strdup(chars);
    (*env)->ReleaseStringUTFChars(env, value, chars);
    return copy;
}

/* Returns a NULL-terminated array of newly allocated strings, or NULL. */
static char **copy_java_string_array(JNIEnv *env, jobjectArray values) {
    if (values == NULL) return NULL;
    const jsize length = (*env)->GetArrayLength(env, values);
    char **result = (char **) calloc((size_t) length + 1, sizeof(char *));
    if (result == NULL) return NULL;
    for (jsize i = 0; i < length; i++) {
        jstring value = (jstring) (*env)->GetObjectArrayElement(env, values, i);
        result[i] = copy_java_string(env, value);
        (*env)->DeleteLocalRef(env, value);
    }
    result[length] = NULL;
    return result;
}

static void free_string_array(char **values) {
    if (values == NULL) return;
    for (char **it = values; *it != NULL; it++) {
        free(*it);
    }
    free(values);
}

static int open_pty_master(char *slave_name, size_t slave_name_size) {
    const int master = posix_openpt(O_RDWR | O_CLOEXEC);
    if (master < 0) return -1;
    if (grantpt(master) != 0 || unlockpt(master) != 0 ||
        ptsname_r(master, slave_name, slave_name_size) != 0) {
        close(master);
        return -1;
    }
    return master;
}

JNIEXPORT jint JNICALL
Java_com_termux_terminal_JNI_createSubprocess(
        JNIEnv *env,
        jclass clazz,
        jstring cmd,
        jstring cwd,
        jobjectArray args,
        jobjectArray envVars,
        jintArray processId,
        jint rows,
        jint columns) {
    (void) clazz;
    char slave_name[128];
    memset(slave_name, 0, sizeof(slave_name));
    const int master = open_pty_master(slave_name, sizeof(slave_name));
    if (master < 0) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "open pty failed: %s", strerror(errno));
        return -1;
    }

    char *command = copy_java_string(env, cmd);
    char *working_dir = copy_java_string(env, cwd);
    char **java_args = copy_java_string_array(env, args);
    char **java_env = copy_java_string_array(env, envVars);

    if (command == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "missing command");
        close(master);
        free(working_dir);
        free_string_array(java_args);
        free_string_array(java_env);
        return -1;
    }

    /* argv = [command, *java_args, NULL] */
    size_t arg_count = 0;
    if (java_args != NULL) {
        while (java_args[arg_count] != NULL) arg_count++;
    }
    char **argv = (char **) calloc(arg_count + 2, sizeof(char *));
    if (argv == NULL) {
        close(master);
        free(command);
        free(working_dir);
        free_string_array(java_args);
        free_string_array(java_env);
        return -1;
    }
    argv[0] = command;
    for (size_t i = 0; i < arg_count; i++) {
        argv[i + 1] = java_args[i];
    }
    argv[arg_count + 1] = NULL;

    const pid_t pid = fork();
    if (pid < 0) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "fork failed: %s", strerror(errno));
        close(master);
        free(argv);
        free(command);
        free(working_dir);
        free_string_array(java_args);
        free_string_array(java_env);
        return -1;
    }

    if (pid == 0) {
        setsid();
        const int slave = open(slave_name, O_RDWR);
        if (slave < 0) _exit(127);
        ioctl(slave, TIOCSCTTY, 0);

        struct winsize size;
        memset(&size, 0, sizeof(size));
        size.ws_row = (unsigned short) rows;
        size.ws_col = (unsigned short) columns;
        ioctl(slave, TIOCSWINSZ, &size);

        dup2(slave, STDIN_FILENO);
        dup2(slave, STDOUT_FILENO);
        dup2(slave, STDERR_FILENO);
        if (slave > STDERR_FILENO) close(slave);
        close(master);

        if (working_dir != NULL && working_dir[0] != '\0') {
            chdir(working_dir);
        }

        execve(command, argv, java_env);
        _exit(127);
    }

    if (processId != NULL) {
        jint process_ids[1];
        process_ids[0] = (jint) pid;
        (*env)->SetIntArrayRegion(env, processId, 0, 1, process_ids);
    }

    free(argv);
    free(command);
    free(working_dir);
    free_string_array(java_args);
    free_string_array(java_env);
    return master;
}

JNIEXPORT void JNICALL
Java_com_termux_terminal_JNI_setPtyWindowSize(JNIEnv *env, jclass clazz, jint fd, jint rows, jint columns) {
    (void) env;
    (void) clazz;
    struct winsize size;
    memset(&size, 0, sizeof(size));
    size.ws_row = (unsigned short) rows;
    size.ws_col = (unsigned short) columns;
    ioctl(fd, TIOCSWINSZ, &size);
}

JNIEXPORT jint JNICALL
Java_com_termux_terminal_JNI_waitFor(JNIEnv *env, jclass clazz, jint pid) {
    (void) env;
    (void) clazz;
    int status = 0;
    if (waitpid(pid, &status, 0) < 0) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return status;
}

JNIEXPORT void JNICALL
Java_com_termux_terminal_JNI_close(JNIEnv *env, jclass clazz, jint fd) {
    (void) env;
    (void) clazz;
    close(fd);
}
