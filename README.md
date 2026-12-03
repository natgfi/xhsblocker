# 右滑屏蔽（EdgeBlocker）

一个只做一件事的 Android 小工具：**在指定应用内，把屏幕左右边缘的触摸吃掉，让"全屏右滑返回"之类的手势彻底失效；退出该应用后自动撤销。**

默认只盯小红书（`com.xingin.xhs`），可以自行增删包名。

## 它解决什么问题

小红书没提供关闭"右滑返回/切页"的开关，这个手势是 App 自己在页面里注册的，系统层没有开关能禁。本 App 用另一条路绕过去：在左右边缘各贴一条透明悬浮窗，把触摸消费掉，底层 App 就收不到右滑了。因为你的手机没有系统边缘返回，所以这样做没有副作用。

## 工作原理

```
[XhsWatchService 无障碍服务]
        监听 TYPE_WINDOW_STATE_CHANGED
        拿到前台包名
                │
      包名在目标列表里？
      ├─ 是 → 发 ACTION_ATTACH 广播
      └─ 否 → 延迟 700ms，用 UsageStats 复核后发 ACTION_DETACH
                │
                ▼
[EdgeBlockService 前台服务]
        收到 ATTACH → WindowManager.addView 左右两条透明遮罩
        收到 DETACH → removeView
        遮罩 OnTouchListener 返回 true，事件不向下传
```

为什么离开时要延迟 + 复核：拉通知栏、弹系统对话框、锁屏这些动作都会让无障碍事件里出现系统包名，如果立刻撤遮罩，回到小红书那一瞬间遮罩跟不上，会闪一下。延迟 700ms 再用 UsageStats 确认前台确实不是目标应用，才真正撤掉。

## 三个权限

| 权限 | 是否必需 | 用途 |
|---|---|---|
| 悬浮窗（显示在其他应用上层） | **必需** | 贴透明遮罩 |
| 无障碍服务 | **必需** | 判断当前前台是不是目标应用 |
| 使用情况访问 | 可选（强烈建议） | 离开时复核前台应用，避免误撤 |

无障碍服务**只读 `event.packageName`**，不读窗口文本、不模拟点击、不截屏，也不上传任何数据。

## 编译出 APK

### 方式一：GitHub Actions（推荐，本机不用装环境）

1. 在 GitHub 新建一个空仓库
2. 把本目录所有文件推上去：
   ```bash
   cd xhs-edge-blocker
   git init && git add -A && git commit -m "init"
   git branch -M main
   git remote add origin https://github.com/你的用户名/你的仓库名.git
   git push -u origin main
   ```
3. 打开仓库的 **Actions** 标签页，等 `Build APK` 跑完（约 3–5 分钟）
4. 点进那次运行，右侧 **Artifacts** 下载 `EdgeBlocker-debug-apk`，解压得到 APK

也可以在 Actions 页面点 **Run workflow** 手动触发。

### 方式二：本机 Android Studio

用 Android Studio 打开本目录，等 Gradle 同步完，菜单 **Build → Build Bundle(s)/APK(s) → Build APK(s)**，产物在 `app/build/outputs/apk/debug/`。

命令行：
```bash
./gradlew :app:assembleDebug
```

## 安装与使用

1. 装好 APK，打开 App
2. 按界面顺序开三个权限（悬浮窗 → 无障碍 → 使用情况访问）
3. 打开总开关
4. 切到小红书，试着右滑——应该滑不动了；切走，遮罩自动消失

## 注意事项

- **国产 ROM 会杀后台**：小米/华为/OPPO/vivo 需要在"应用信息 → 电池/省电策略"里设成**无限制**，并允许**自启动**，否则无障碍服务被杀后自动开关会失效。App 里有按钮直接跳电池设置。
- **遮罩宽度默认 40dp**：太窄拦不住快速右滑，太宽会盖住底部导航两侧。App 里可拖动调节，改完立即生效。
- **小红书包名**：主流版本是 `com.xingin.xhs`。如果装的是特殊渠道版，用包名查看器核对后在 App 里改。
- **想顺带屏蔽别的 App**：在"目标应用"里加包名，逗号分隔。
- **debug 签名**：Actions 出的是 debug 版，自己用没问题。要给别人用建议自己生成 keystore 配签名（改 `app/build.gradle` 的 `signingConfigs`）。

## 隐私

不联网、不申请网络权限、不收集任何数据。全部配置存在本机 DataStore 里。

## 技术栈

Kotlin · Jetpack Compose 未使用（纯 View，减小体积）· DataStore Preferences · WindowManager 悬浮窗 · AccessibilityService · UsageStatsManager · 前台服务

## 许可

MIT
