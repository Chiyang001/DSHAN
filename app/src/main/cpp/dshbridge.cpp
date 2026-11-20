#include <jni.h>
#include <node.h>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>
#include <vector>
#include <unistd.h>
#include <fcntl.h>

namespace {
constexpr size_t startupLogLimit = 64 * 1024;
std::mutex startupLogMutex;
std::string startupLog;
bool captureStartupLog = true;

void redirectStartupOutput() {
    int ends[2];
    if (pipe2(ends, O_CLOEXEC) != 0) return;
    std::thread([input = ends[0]] {
        char buffer[4096];
        for (;;) {
            ssize_t bytes = TEMP_FAILURE_RETRY(read(input, buffer, sizeof(buffer)));
            if (bytes <= 0) break;
            std::lock_guard<std::mutex> lock(startupLogMutex);
            if (!captureStartupLog) continue;
            startupLog.append(buffer, static_cast<size_t>(bytes));
            if (startupLog.size() > startupLogLimit) startupLog.erase(0, startupLog.size() - startupLogLimit);
        }
        close(input);
    }).detach();
    dup2(ends[1], STDOUT_FILENO);
    dup2(ends[1], STDERR_FILENO);
    close(ends[1]);
}
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_app_dsh_android_NodeRuntime_readStartupOutput(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(startupLogMutex);
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(startupLog.size()));
    if (bytes != nullptr && !startupLog.empty()) {
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(startupLog.size()),
            reinterpret_cast<const jbyte*>(startupLog.data()));
    }
    return bytes;
}

extern "C" JNIEXPORT void JNICALL
Java_app_dsh_android_NodeRuntime_clearStartupOutput(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(startupLogMutex);
    captureStartupLog = false;
    std::string().swap(startupLog);
}

static std::string utf(JNIEnv* env, jstring value) {
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_app_dsh_android_NodeRuntime_start(JNIEnv* env, jclass,
        jstring home, jstring cache, jstring dshHome, jstring token,
        jstring script, jstring patch, jstring storageRoot, jstring flockLibrary) {
    std::string homePath = utf(env, home);
    std::string cachePath = utf(env, cache);
    std::string dshHomePath = utf(env, dshHome);
    std::string bridgeToken = utf(env, token);
    std::string scriptPath = utf(env, script);
    std::string patchPath = utf(env, patch);
    std::string storageRootPath = utf(env, storageRoot);
    std::string flockLibraryPath = utf(env, flockLibrary);
    setenv("DSH_ANDROID_FLOCK_LIBRARY", flockLibraryPath.c_str(), 1);
    std::string ptyLibraryPath = flockLibraryPath.substr(0, flockLibraryPath.find_last_of('/') + 1) + "libdshpty.so";
    setenv("DSH_ANDROID_PTY_LIBRARY", ptyLibraryPath.c_str(), 1);
    std::string nodeExecutable = flockLibraryPath.substr(0, flockLibraryPath.find_last_of('/') + 1) + "libdshnode.so";
    setenv("DSH_ANDROID_NODE", nodeExecutable.c_str(), 1);
    setenv("HOME", homePath.c_str(), 1);
    setenv("TMPDIR", cachePath.c_str(), 1);
    setenv("DSH_HOME", dshHomePath.c_str(), 1);
    setenv("DSH_ANDROID_STORAGE_ROOT", storageRootPath.c_str(), 1);
    setenv("DSH_ANDROID_BRIDGE_TOKEN", bridgeToken.c_str(), 1);
    std::string urlFile = homePath + "/dsh-web-url";
    setenv("DSH_ANDROID_URL_FILE", urlFile.c_str(), 1);
    setenv("NODE_COMPILE_CACHE", cachePath.c_str(), 1);
    setenv("NODE_OPTIONS", "--max-old-space-size=512", 1);
    setenv("PATH", "/system/bin:/system/xbin", 1);
    setenv("SHELL", "/system/bin/sh", 1);
    setenv("TERM", "xterm-256color", 1);
    chdir(homePath.c_str());
    redirectStartupOutput();

    std::string preloadPath = scriptPath.substr(0, scriptPath.find("/node_modules/")) + "/mobile-bootstrap.cjs";
    std::vector<std::string> args = {"node", "--expose-internals", "--require", preloadPath,
        scriptPath, "--profile", "web",
        "--patch", patchPath, "--no-open", "--host", "127.0.0.1", "--port", "3080"};
    size_t bytes = 0;
    for (const auto& arg : args) bytes += arg.size() + 1;
    std::vector<char> buffer(bytes);
    std::vector<char*> argv;
    char* cursor = buffer.data();
    for (const auto& arg : args) {
        memcpy(cursor, arg.c_str(), arg.size() + 1);
        argv.push_back(cursor);
        cursor += arg.size() + 1;
    }
    return node::Start(static_cast<int>(argv.size()), argv.data());
}
