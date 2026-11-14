# Crashlytics 在部分平台上会引用 Android 16 的 ProfilingResult 类；
# 编译 SDK 的平台 jar 可能暂时没有这个类，但运行时由系统提供。
-dontwarn android.os.ProfilingResult
