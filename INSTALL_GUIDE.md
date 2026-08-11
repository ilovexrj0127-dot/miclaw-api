# MiclawAPI 安装与使用指南

## 项目简介

MiclawAPI 是一个 Android 应用，将小米 Miclaw AI 以 **OpenAI 兼容的 HTTP API** 形式暴露在本地服务器（默认端口 9120）。你可以通过标准的 OpenAI API 格式调用 Miclaw AI。

---

## 安装步骤

### 1. 允许安装未知来源应用

由于 APK 未签名，需要在设备设置中允许安装：

**Android 8.0+ 路径：**
- 设置 → 安全 → 安装未知应用
- 找到你用来安装 APK 的文件管理器/浏览器，开启"允许此来源"

**或者：**
- 设置 → 应用和通知 → 特殊应用权限 → 安装未知应用

### 2. 安装 APK

1. 将 `app-release-unsigned.apk` 传输到设备
2. 点击 APK 文件安装
3. 如果提示"签名不一致"，需要先卸载旧版本（如果有）

### 3. 启动应用

1. 找到桌面上的 **MiclawAPI** 图标
2. 点击启动
3. 应用会作为 **前台服务** 运行，状态栏会显示通知

---

## 使用方法

### 前置条件

#### 方案 A：有 Root 权限（推荐）

如果你的设备已 Root，应用会自动从系统账号数据库读取 Miclaw 的 `serviceToken`，无需手动配置。

#### 方案 B：无 Root 权限

需要手动设置 Token：

```bash
# 1. 获取你的 serviceToken
# 方法1：从 Miclaw App 数据库读取（需要root）
# 方法2：从 Miclaw 网页版抓包获取

# 2. 调用 API 设置 Token
curl -X POST http://127.0.0.1:9120/api/v1/token \
  -H "Content-Type: application/json" \
  -d '{"token": "你的serviceToken"}'
```

---

## 配置 hosts 文件

为了让应用能正常工作，需要将 Miclaw API 域名解析到本地：

### 方法 1：使用 MT 管理器（推荐，需要root）

1. 打开 MT 管理器
2. 进入 `/system/etc/hosts`（或 `/etc/hosts`）
3. 添加以下行：
   ```
   127.0.0.1 api.miclaw.xiaomi.net
   ```
4. 保存并重启应用

### 方法 2：使用终端命令（需要root）

```bash
# 添加 hosts 记录
echo "127.0.0.1 api.miclaw.xiaomi.net" >> /system/etc/hosts

# 或者
echo "127.0.0.1 api.miclaw.xiaomi.net" >> /etc/hosts
```

### 方法 3：使用 Magisk 模块（推荐）

如果你使用 Magisk，可以安装 ** hosts ** 模块来修改 hosts 文件而不影响系统分区。

---

## API 使用示例

### 1. 检查服务状态

```bash
curl http://127.0.0.1:9120/v1/models
```

### 2. 发送聊天请求（流式）

```bash
curl -X POST http://127.0.0.1:9120/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "miclaw",
    "messages": [
      {"role": "user", "content": "你好，请介绍一下你自己"}
    ],
    "stream": true
  }'
```

### 3. 发送聊天请求（非流式）

```bash
curl -X POST http://127.0.0.1:9120/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "miclaw",
    "messages": [
      {"role": "user", "content": "你好，请介绍一下你自己"}
    ],
    "stream": false
  }'
```

### 4. 设置 Token

```bash
curl -X POST http://127.0.0.1:9120/api/v1/token \
  -H "Content-Type: application/json" \
  -d '{"token": "你的serviceToken"}'
```

### 5. 查看 Token 状态

```bash
curl http://127.0.0.1:9120/api/v1/token
```

---

## Python 示例

```python
import requests

# 本地 API 地址
API_URL = "http://127.0.0.1:9120/v1/chat/completions"

# 发送请求
response = requests.post(API_URL, json={
    "model": "miclaw",
    "messages": [
        {"role": "user", "content": "请用Python写一个快速排序算法"}
    ],
    "stream": False
})

# 打印结果
print(response.json()["choices"][0]["message"]["content"])
```

---

## 常见问题

### Q1: 安装失败 "签名不一致"

**原因**：APK 使用测试签名，但设备上可能有同包名的其他应用。

**解决方案**：
```bash
# 卸载旧版本
adb uninstall com.miclaw.api

# 重新安装
adb install app-release-unsigned.apk
```

### Q2: 启动后闪退

**可能原因**：
1. 缺少必要的权限
2. Android 版本不兼容
3. 缺少系统组件

**解决方案**：
1. 检查应用权限设置
2. 查看 logcat 日志：
   ```bash
   adb logcat -s MiclawApiService
   ```

### Q3: API 返回 401 未授权

**原因**：Token 未设置或已过期。

**解决方案**：
1. 检查 Token 状态：
   ```bash
   curl http://127.0.0.1:9120/api/v1/token
   ```
2. 重新设置 Token：
   ```bash
   curl -X POST http://127.0.0.1:9120/api/v1/token \
     -H "Content-Type: application/json" \
     -d '{"token": "新token"}'
   ```

### Q4: 无法连接到 API

**检查项**：
1. 应用是否在运行（状态栏通知）
2. hosts 文件是否正确配置
3. 端口是否被占用：
   ```bash
   netstat -tlnp | grep 9120
   ```

---

## 高级配置

### 修改默认端口

如果需要修改默认端口（9120），需要修改 `App.kt` 中的 `getPort()` 方法：

```kotlin
// App.kt
fun getPort(): Int = 9120  // 修改这里
```

### 开机自启

应用已配置开机自启（BootReceiver），设备重启后会自动启动服务。

---

## 卸载应用

```bash
adb uninstall com.miclaw.api
```

或者在设备上长按应用图标 → 卸载。

---

## 技术规格

| 项目 | 说明 |
|------|------|
| **包名** | com.miclaw.api |
| **默认端口** | 9120 |
| **API 格式** | OpenAI 兼容 |
| **需要权限** | INTERNET, FOREGROUND_SERVICE, BOOT_COMPLETED |
| **Android 版本** | 5.0+ (API 21+) |
| **Root 要求** | 可选（推荐，用于自动读取 Token） |

---

## 相关链接

- **GitHub 仓库**：https://github.com/ilovexrj0127-dot/miclaw-api
- **原始项目**：https://github.com/guocheng1378/miclaw-api
- **Miclaw 官方**：https://www.miclaw.xiaomi.net

---

## 许可证

MIT License

---

**最后更新**：2026-08-11
