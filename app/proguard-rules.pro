# 无障碍服务不能被混淆改名，否则系统在 manifest 里找不到类
-keep class com.edgeblocker.app.XhsWatchService { *; }
-keep class com.edgeblocker.app.EdgeBlockService { *; }
-keep class com.edgeblocker.app.** { *; }
