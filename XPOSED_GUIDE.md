# MiclawAPI Xposed 模块 使用指南

## 项目简介

这是一个 **LSPosed/Xposed 模块**，用于 Hook 小米 Miclaw 应用，为其添加 OpenAI 兼容的 HTTP API 接口。

---

## 功能特性

✅ **自动 Hook Miclaw 应用** - 在 Miclaw 进程内运行  
✅ **自动读取 serviceToken** - 从系统账号数据库获取（需要 root）  
✅ **HTTP API 服务器** - 在 `127.0.0.1:9120` 启动  
✅ **OpenAI 兼容格式** - 支持标准的 chat completions API  
✅ **无需独立应用** - 直接注入到 Miclaw 应用中  

---

## 前置要求

### 必需
- **Root 权限** - 设备需要已 Root
- **LSPosed 框架** - 已安装并激活
- **小米 Miclaw 应用** - 已安装在设备上

### 推荐
- **Magisk** - 用于管理 Root 权限
- **Zygisk** - LSPosed 推荐启用

---

## 安装步骤

### 1. 安装 LSPosed 框架

如果你还没有安装 LSPosed：

1. 下载最新版 LSPosed：
   - GitHub: https://github.com/LSPosed/LSPosed/releases
   - 选择 **Zygisk 版本**（推荐）

2. 通过 Magisk 安装：
   - 打开 Magisk Manager
   - 模块 → 从本地安装
   - 选择下载的 zip 文件
   - 重启设备

3. 验证安装：
   - 打开 LSPosed Manager
   - 确认显示"已激活"

### 2. 安装 MiclawAPI Xposed 模块

#### 方法 1：从 GitHub Actions 下载（推荐）

1. 打开 GitHub 仓库：
   https://github.com/ilovexrj0127-dot/miclaw-api/actions

2. 点击最新的构建

3. 在 **Artifacts** 部分下载：
   - `MiclawAPI-xposed-module.zip`

4. 解压得到 `app-release.apk`

5. 安装 APK：
   ```bash
   adb install app-release.apk
   ```

#### 方法 2：自行构建

```bash
git clone https://github.com/ilovexrj0127-dot/miclaw-api.git
cd miclaw-api
./gradlew :xposed-module:assembleRelease
# APK 位于: xposed-module/build/outputs/apk/release/app-release.apk
```

### 3. 激活模块

1. 打开 **LSPosed Manager**

2. 进入 **模块** 列表

3. 找到 **MiclawAPI Xposed**

4. 点击启用开关

5. 在作用域中勾选：
   - ✅ **小米 Miclaw**（com.xiaomi.miclaw）

6. **强制停止** Miclaw 应用，或重启设备

---

## 使用方法

### 启动服务

模块激活后，**启动小米 Miclaw 应用**，HTTP API 服务会自动启动。

验证服务是否运行：
```bash
curl http://127.0.0.1:9120/v1/models
```

### API 端点

| 端点 | 方法 | 说明 |
|------|------|------|
| `/v1/models` | GET | 获取可用模型列表 |
| `/v1/chat/completions` | POST | 发送聊天请求 |
| `/api/v1/token` | GET | 查看 Token 状态 |
| `/api/v1/token` | POST | 手动设置 Token |

### 发送聊天请求

```bash
curl -X POST http://127.0.0.1:9120/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{
    "model": "miclaw",
    "messages": [
      {"role": "user", "content": "你好，请介绍一下你自己"}
    ]
  }'
```

### Python 示例

```python
import requests

response = requests.post(
    "http://127.0.0.1:9120/v1/chat/completions",
    json={
        "model": "miclaw",
        "messages": [
            {"role": "user", "content": "用Python写一个快速排序"}
        ]
    }
)

print(response.json()["choices"][0]["message"]["content"])
```

### 设置 Token（如果自动读取失败）

```bash
curl -X POST http://127.0.0.1:9120/api/v1/token \
  -H "Content-Type: application/json" \
  -d '{"token": "你的serviceToken"}'
```

---

## 配置 hosts 文件

为了让 API 请求正常工作，需要将 Miclaw 域名解析到本地：

```bash
# 需要 root 权限
echo "127.0.0.1 api.miclaw.xiaomi.net" >> /system/etc/hosts
```

或者使用 Magisk 模块修改 hosts 文件。

---

## 故障排除

### 1. 模块未生效

**检查项：**
- LSPosed 是否已激活
- 模块是否已启用
- 作用域是否勾选了 Miclaw 应用
- 是否重启了 Miclaw 应用或设备

**解决方法：**
```bash
# 查看 LSPosed 日志
adb logcat -s LSPosed

# 查看模块日志
adb logcat -s MiclawXposed
```

### 2. 无法连接 API

**检查项：**
- Miclaw 应用是否在运行
- 端口 9120 是否被占用
- hosts 文件是否正确配置

```bash
# 检查端口
netstat -tlnp | grep 9120

# 查看进程
ps aux | grep miclaw
```

### 3. Token 未自动读取

**可能原因：**
- 没有 Root 权限
- 系统账号数据库路径不对
- Miclaw 未登录账号

**解决方法：**
```bash
# 手动设置 Token
curl -X POST http://127.0.0.1:9120/api/v1/token \
  -H "Content-Type: application/json" \
  -d '{"token": "你的token"}'
```

### 4. 应用闪退

**查看日志：**
```bash
adb logcat -s MiclawXposed,AndroidRuntime
```

---

## 与独立版本的区别

| 特性 | Xposed 模块版 | 独立 APK 版 |
|------|---------------|-------------|
| 需要安装独立应用 | ❌ | ✅ |
| 需要 Root | ✅ | 可选 |
| 需要 LSPosed | ✅ | ❌ |
| 自动读取 Token | ✅ | ✅ |
| 进程隔离 | ❌（在 Miclaw 进程内） | ✅ |
| 稳定性 | 更高 | 一般 |
| 兼容性 | 需要 LSPosed | 更广 |

---

## 技术规格

| 项目 | 说明 |
|------|------|
| **包名** | com.miclaw.xposed |
| **目标应用** | com.xiaomi.miclaw |
| **API 端口** | 9120 |
| **API 格式** | OpenAI 兼容 |
| **Android 版本** | 7.0+ (API 24+) |
| **Xposed API** | 82 |
| **LSPosed** | 1.9+ |

---

## 相关链接

- **GitHub 仓库**：https://github.com/ilovexrj0127-dot/miclaw-api
- **LSPosed**：https://github.com/LSPosed/LSPosed
- **Xposed Framework**：https://repo.xposed.info/

---

## 卸载模块

1. 打开 LSPosed Manager
2. 找到 MiclawAPI Xposed 模块
3. 禁用并删除
4. 卸载模块 APK：
   ```bash
   adb uninstall com.miclaw.xposed
   ```

---

**最后更新**：2026-08-11
