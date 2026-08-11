# MiclawAPI 构建指南

## 项目概述

MiclawAPI 是一个将小米 Miclaw 的 AI 能力暴露为本地 OpenAI 兼容 HTTP API 的 Android 应用。它通过读取系统小米账号数据库获取 serviceToken，然后调用 Miclaw API 代理请求。

### 核心功能

- **本地 HTTP 服务器**：监听 `127.0.0.1:9120`
- **OpenAI 兼容 API**：支持 `/v1/chat/completions`、`/v1/models`、`/health` 等端点
- **自动 Token 加载**：从系统账号数据库读取 serviceToken（需要 root）
- **开机自启**：通过 BootReceiver 实现

### 项目结构

```
miclaw-api/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/miclaw/api/
│   │   ├── App.kt                 # Application
│   │   ├── MainService.kt        # 前台服务
│   │   ├── MiclawClient.kt       # HTTP 调用客户端
│   │   ├── OpenAIServer.kt       # HTTP API 服务器
│   │   └── BootReceiver.kt       # 开机自启
│   └── java/fi/iki/elonen/
│       └── NanoHTTPD.java         # 嵌入式 HTTP 服务器
├── ksu-module/                    # KernelSU 模块
│   ├── module.prop
│   ├── service.sh
│   ├── post-fs-data.sh
│   └── system/app/MiclawApi/      # APK 放这里
├── build.gradle
└── settings.gradle
```

## 构建前提

### 必需环境

1. **JDK 17**（推荐 OpenJDK）
2. **Android SDK**（API 36）
3. **Gradle 8.9**（项目自带 wrapper）

### 可选环境

- Android Studio（图形界面构建）
- adb 命令行工具（推送安装）

## 构建方法

### 方法 1：使用 Android Studio

1. 打开 Android Studio
2. 选择 "Open an Existing Project"
3. 导航到项目目录并打开
4. 等待 Gradle 同步完成
5. 点击 "Build" -> "Build Bundle(s) / APK(s)" -> "Build APK(s)"

### 方法 2：命令行构建

```bash
# 1. 进入项目目录
cd miclaw-api

# 2. 确保 gradlew 有执行权限
chmod +x gradlew

# 3. 构建 Release APK
./gradlew :app:assembleRelease

# 4. APK 输出位置
# app/build/outputs/apk/release/app-release.apk
```

### 方法 3：打包 KernelSU 模块

```bash
# 1. 构建 APK（同上）

# 2. 复制 APK 到模块目录
cp app/build/outputs/apk/release/app-release.apk ksu-module/system/app/MiclawApi/MiclawApi.apk

# 3. 打包模块
cd ksu-module && zip -r ../MiclawAPI-v1.0.0.zip . && cd ..

# 4. 输出文件：MiclawAPI-v1.0.0.zip
```

## 安装方法

### 方式 1：KernelSU 模块（推荐）

1. 将 `MiclawAPI-v1.0.0.zip` 传到手机
2. 打开 KernelSU 管理器
3. 点击 "安装" -> 选择 zip 文件
4. 重启设备
5. 启动服务：`adb shell am startservice -n com.miclaw.api/.MainService`

### 方式 2：手动安装（需要 root）

```bash
# 1. 推送到系统分区
adb root
adb remount
adb push app/build/outputs/apk/release/app-release.apk /system/app/MiclawApi/MiclawApi.apk
adb reboot

# 2. 启动服务
adb shell am startservice -n com.miclaw.api/.MainService
```

## 配置使用

### 1. 配置 signaldock

1. 打开 signaldock → AI 设置
2. 选择"自定义"预设
3. 填写：
   - **API Key**：任意值（如 `sk-dummy`）
   - **Base URL**：`http://127.0.0.1:9120/v1`
   - **Model ID**：`miclaw`
4. 保存

### 2. API 端点

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/v1/chat/completions` | 聊天补全（OpenAI 格式） |
| GET  | `/v1/models` | 模型列表 |
| GET  | `/health` | 健康检查 |
| POST | `/token` | 手动设置 token |

### 3. 测试 API

```bash
# 健康检查
curl http://127.0.0.1:9120/health

# 获取模型列表
curl http://127.0.0.1:9120/v1/models

# 聊天请求
curl http://127.0.0.1:9120/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "miclaw",
    "messages": [
      {"role": "user", "content": "你好"}
    ]
  }'
```

## 常见问题

### 1. 服务无法启动

**错误**：`Miclaw API 未配置或不可用`

**解决方案**：
- 确保设备已 root
- 确保已登录小米账号
- 尝试手动设置 token：
  ```bash
  curl -X POST http://127.0.0.1:9120/token \
    -H "Content-Type: application/json" \
    -d '{"token": "你的serviceToken"}'
  ```

### 2. 返回 401 错误

**原因**：serviceToken 过期或无效

**解决方案**：
- 重新登录小米账号
- 重启服务

### 3. 构建失败

**错误**：`JAVA_HOME is not set`

**解决方案**：
```bash
# 安装 OpenJDK 17
sudo apt install openjdk-17-jdk-headless

# 设置 JAVA_HOME
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
```

### 4. targetSdkVersion 兼容性

项目使用 `targetSdk 36`，在某些设备上可能导致崩溃。

**解决方案**：修改 `app/build.gradle`：
```gradle
android {
    defaultConfig {
        targetSdk 33  // 降低到 33
    }
}
```

## 技术细节

### Token 加载机制

MiclawClient 从系统数据库读取 token：
- 数据库路径：`/data/system_ce/0/accounts_ce.db`
- 账号类型：`com.xiaomi`
- Token 类型：`osbotapi`

### API 调用流程

1. 接收 OpenAI 格式请求
2. 使用 serviceToken + cUserId 构造 Cookie
3. 调用 `https://api.miclaw.xiaomi.net/osbot/pc/llm/v1/chat/completions`
4. 返回 OpenAI 格式响应

### 安全说明

- API 仅监听 `127.0.0.1`（本地回环），不暴露到网络
- 需要 root 权限才能读取系统账号数据库
- serviceToken 存储在内存中，重启后需要重新加载

## 许可证

MIT License
