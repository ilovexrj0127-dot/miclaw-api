# MiclawAPI — Miclaw → OpenAI 兼容 HTTP API

将小米 Miclaw 的 AI 能力暴露为本地 OpenAI 兼容 API，供 signaldock 等应用调用。

## 架构

```
signaldock  ──HTTP POST──▸  localhost:9120/v1/chat/completions
                                  │
                                  ▼
                          MiclawAPI (system app)
                                  │
                                  ▼ AIDL Binder
                          Miclaw ExternalAgentService
                                  │
                                  ▼
                          AI 模型响应
```

## 安装

### 方式 1：KSU 模块（推荐）

1. 构建 APK：`./gradlew :app:assembleRelease`
2. 将 APK 复制到模块目录：
   ```bash
   cp app/build/outputs/apk/release/app-release.apk ksu-module/system/app/MiclawApi/MiclawApi.apk
   ```
3. 打包模块：
   ```bash
   cd ksu-module && zip -r ../MiclawAPI-v1.0.0.zip . && cd ..
   ```
4. 在 KernelSU 管理器中安装 zip

### 方式 2：手动安装

```bash
# 构建
./gradlew :app:assembleRelease

# 推送到系统分区
adb root
adb remount
adb push app/build/outputs/apk/release/app-release.apk /system/app/MiclawApi/MiclawApi.apk
adb reboot

# 启动服务
adb shell am startservice -n com.miclaw.api/.MainService
```

## 使用

### 配置 signaldock

1. 打开 signaldock → AI 设置
2. 选择"自定义"预设
3. 填写：
   - **API Key**：任意值（如 `sk-dummy`）
   - **Base URL**：`http://127.0.0.1:9120/v1`
   - **Model ID**：`miclaw`
4. 保存

### API 端点

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/v1/chat/completions` | 聊天补全（OpenAI 格式） |
| GET  | `/v1/models` | 模型列表 |
| GET  | `/health` | 健康检查 |

### 请求示例

```bash
curl http://127.0.0.1:9120/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "miclaw",
    "messages": [
      {"role": "user", "content": "你好，帮我看看这张截图"}
    ]
  }'
```

带图片：

```bash
curl http://127.0.0.1:9120/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "miclaw",
    "messages": [
      {
        "role": "user",
        "content": [
          {"type": "text", "text": "这是什么？"},
          {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64,/9j/4AAQ..."}}
        ]
      }
    ]
  }'
```

## 前置条件

- Android 12+ (API 31+)
- 已安装 Miclaw（com.aios.osbot）
- Miclaw 已登录并可用
- KernelSU（KSU 模块方式）或 root 访问（手动方式）

## 注意事项

- API 仅监听 `127.0.0.1`（本地回环），不暴露到网络
- 需要 `com.aios.osbot.permission.EXTERNAL_AGENT` 权限
- 系统 app（`sharedUserId=system`）自动获得该权限
- Miclaw 的响应速度取决于其使用的 AI 模型

## 项目结构

```
miclaw-api/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── aidl/com/aios/apptoolsdk/aidl/    # Miclaw AIDL 接口
│   ├── java/com/miclaw/api/
│   │   ├── App.kt                 # Application
│   │   ├── MainService.kt        # 前台服务
│   │   ├── MiclawClient.kt       # AIDL 绑定客户端
│   │   ├── OpenAIServer.kt       # HTTP API 服务器
│   │   └── BootReceiver.kt       # 开机自启
│   └── java/fi/iki/elonen/
│       └── NanoHTTPD.java         # 嵌入式 HTTP 服务器
├── ksu-module/                    # KernelSU 模块
│   ├── module.prop
│   ├── service.sh
│   ├── post-fs-data.sh
│   └── system/app/MiclawApi/      # APK 放这里
└── build.gradle
```

## 许可证

MIT
