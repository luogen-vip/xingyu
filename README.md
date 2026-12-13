# 星语 XingYu

Matrix + XMPP 双协议的 Android 即时通讯客户端。Kotlin + Jetpack Compose 编写，全部功能对接真实协议服务器，不含任何模拟数据。

- 应用 ID：`com.luogen.xingyu`
- 版本：1.0.0 (versionCode 1)
- 作者：罗根
- 最低系统：Android 7.0（API 24），目标 API 34

## 功能

**账号与连接**

- Matrix（Client-Server API，OkHttp 直连）与 XMPP（Smack 4.4.8）双协议
- 内置 6 个 Matrix、6 个 XMPP 公共服务器，可自定义服务器地址
- 应用内登录、注册；服务器不支持应用内注册时提供网页注册入口
- 多账号保存与切换、快捷登录、会话令牌自动续连
- 断线自动重连（XMPP ReconnectionManager / Matrix sync 循环）、连接状态横幅

**聊天**

- 单聊、群聊、公开群/私有群、群 ID 加入、邀请、踢人、拉黑、设置管理员
- 文本、图片、视频、语音、文件、位置、名片、表情、通话记录消息
- 图片上传进度、下载、保存相册；文件用系统应用打开
- 语音按住录音（MediaRecorder，m4a），最长 60 秒
- 回复引用、@提及、编辑、撤回（2 分钟内）、删除、表情回应、置顶消息
- 转发到任意会话、聊天内搜索、草稿保存
- 正在输入、已读回执、送达状态（单勾/双勾/已读）
- 气泡样式（4 种）、自定义聊天背景、会话置顶与免打扰

**好友与动态**

- 搜索用户、加好友、好友申请同意/拒绝、删除好友、黑名单
- 动态（朋友圈）：发布文字/图片/视频、可见范围、点赞、评论、删除
- Matrix 端动态落在 `#moments-<local>:<domain>` 房间，XMPP 端落在 `moments@conference.<domain>`，通过自定义命名空间 `vip.luogen:moment` 同步

**音视频通话**

- WebRTC（io.github.webrtc-sdk）点对点通话，STUN 打洞
- 语音/视频、群通话（mesh 多连接）、静音、开关摄像头、前后摄像头切换、免提/听筒
- 来电全屏通知与接听/挂断按钮，通话计时

**通知与保活**

- 4 个通知渠道（消息/通话/服务/动态）
- MessagingStyle + 快捷回复（RemoteInput）、提及与好友申请特殊通知
- 前台服务保持长连接，20 秒看门狗重连，进程被杀后 AlarmManager 拉起，开机自启
- 自定义铃声（系统铃声选择器）

**其它**

- 深色/浅色/跟随系统主题、动态取色、中英文切换
- 通知内容隐藏、已读回执开关、正在输入开关、在线状态开关
- 存储占用统计与缓存清理、电池优化入口
- 用户协议、隐私政策、关于页

## 构建

```bash
# 需要 JDK 17 与 Android SDK 34
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleRelease
```

签名：把 `luogen-release.p12` 放到 `keystore/`，默认别名 `luogen`，密码可用环境变量覆盖：

```
XINGYU_KEYSTORE / XINGYU_STORE_PASSWORD / XINGYU_KEY_ALIAS / XINGYU_KEY_PASSWORD
```

没有 keystore 时自动构建未签名包，不影响编译。

### GitHub Actions

推送到 `main` 自动编译。需要签名时在仓库 Secrets 配置：

- `KEYSTORE_BASE64`：p12 的 base64
- `STORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`

## 实现边界（重要）

- 消息加密取决于服务器与房间配置；本客户端未实现端到端加密（Olm/Megolm、OMEMO），请不要在不可信服务器上传敏感内容。
- 通话使用 STUN 直连，没有 TURN 中继；双方都在对称 NAT 后可能无法接通。
- Matrix 的用户搜索依赖服务器提供 `/user_directory/search`；XMPP 无统一用户目录，需知道完整 JID。
- 动态、名片、通话信令使用自定义扩展命名空间，只有星语客户端之间能完整互通；其它客户端会忽略这些扩展。
- 公共服务器的注册可能要求邮箱或人机验证，需先在网页完成。

## 目录

```
app/src/main/java/com/luogen/xingyu
├── chat/          Engine：全局状态编排、消息分发、持久化
├── core/          Backend 接口、服务器预设
├── matrix/        Matrix C-S API 封装与 Backend 实现
├── xmpp/          Smack 封装与 Backend 实现
├── call/          WebRTC 通话管理
├── notify/        通知、前台服务、开机自启、通知动作
├── data/          数据模型与本地存储
├── ui/            Compose 界面（登录、会话、联系人、动态、设置、群管理、通话）
└── util/          文件、录音、时间格式化
```

## 许可

第三方库：Smack（Apache-2.0）、WebRTC（BSD-3-Clause）、Coil（Apache-2.0）、OkHttp（Apache-2.0）、Jetpack Compose（Apache-2.0）。