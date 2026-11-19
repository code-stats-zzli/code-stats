# Ollama 本地 AI 聊天测试示例

> 地址：`http://127.0.0.1:11434`
> 模型：`deepseek-r1:1.5b`（已安装，1.12 GB）
> 环境：Windows + curl（Git Bash）；Ollama v0.40.16
> 说明：本文所有命令均已实测跑通，可直接复制运行。

---

## 0. 前置检查

先确认服务在跑、模型装好了：

```bash
# 查版本 —— 能返回版本号说明服务正常
curl -s http://127.0.0.1:11434/api/version
# 预期：{"version":"0.40.16"}

# 查已装模型
curl -s http://127.0.0.1:11434/api/tags
```

如果连接失败，先双击 `D:\ollama-app\start-server.cmd` 启动服务（保持窗口开着）。

> **服务未运行？** 用便携版启动：
> ```bash
> cd /d/ollama-app
> OLLAMA_MODELS='D:\ollama-models' ./ollama-core/ollama.exe serve
> ```

---

## 1. 最简单的对话（非流式，一次返回）

```bash
curl -s http://127.0.0.1:11434/api/chat -d "{
  \"model\": \"deepseek-r1:1.5b\",
  \"messages\": [
    {\"role\": \"user\", \"content\": \"用一句话介绍你自己\"}
  ],
  \"stream\": false
}"
```

返回示例：

```json
{
  "model": "deepseek-r1:1.5b",
  "message": {
    "role": "assistant",
    "content": "您好！我是由中国的深度求索（DeepSeek）公司开发的智能助手 DeepSeek-R1..."
  },
  "done": true,
  "total_duration": 8700000000
}
```

取回答内容（配合 Python 解析）：

```bash
curl -s http://127.0.0.1:11434/api/chat -d "{
  \"model\": \"deepseek-r1:1.5b\",
  \"messages\": [{\"role\": \"user\", \"content\": \"1+1等于几？\"}],
  \"stream\": false
}" | python -c "import sys,json; print(json.load(sys.stdin)['message']['content'])"
```

---

## 2. 多轮对话（带上下文）

把历史消息都放进 `messages` 数组，模型就能记住前文：

```bash
curl -s http://127.0.0.1:11434/api/chat -d "{
  \"model\": \"deepseek-r1:1.5b\",
  \"messages\": [
    {\"role\": \"user\", \"content\": \"我叫小明，记住这个名字\"},
    {\"role\": \"assistant\", \"content\": \"好的，小明，我已经记住了。\"},
    {\"role\": \"user\", \"content\": \"我叫什么名字？\"}
  ],
  \"stream\": false
}"
```

---

## 3. 流式输出（像聊天窗口一样逐字返回）

把 `stream` 设为 `true`，返回的是一行一行的 JSON，最后一行 `done: true`：

```bash
curl -s http://127.0.0.1:11434/api/chat -d "{
  \"model\": \"deepseek-r1:1.5b\",
  \"messages\": [{\"role\": \"user\", \"content\": \"讲个简短的故事\"}],
  \"stream\": true
}"
```

只拼接出纯文本：

```bash
curl -s http://127.0.0.1:11434/api/chat -d "{
  \"model\": \"deepseek-r1:1.5b\",
  \"messages\": [{\"role\": \"user\", \"content\": \"讲个简短的故事\"}],
  \"stream\": true
}" | python -c "
import sys, json
for line in sys.stdin:
    if line.strip():
        d = json.loads(line)
        print(d.get('message', {}).get('content', ''), end='', flush=True)
print()
"
```

---

## 4. 单轮生成接口 `/api/generate`

适合不需要多轮上下文的一次性问答：

```bash
curl -s http://127.0.0.1:11434/api/generate -d "{
  \"model\": \"deepseek-r1:1.5b\",
  \"prompt\": \"把这句话翻译成英文：今天天气很好\",
  \"stream\": false
}" | python -c "import sys,json; print(json.load(sys.stdin)['response'])"
```

---

## 5. 参数调节（温度 / 上下文长度）

```bash
curl -s http://127.0.0.1:11434/api/chat -d "{
  \"model\": \"deepseek-r1:1.5b\",
  \"messages\": [{\"role\": \"user\", \"content\": \"写一句诗\"}],
  \"stream\": false,
  \"options\": {
    \"temperature\": 0.6,
    \"num_ctx\": 4096,
    \"num_predict\": 256
  }
}"
```

> DeepSeek-R1 官方建议 `temperature=0.6`。`num_ctx` 是上下文窗口（4096 适合本机），`num_predict` 限制最多生成多少 token。

---

## 6. Python 脚本版（可直接跑）

保存为 `chat.py`，运行 `python chat.py`：

```python
import json
import urllib.request

URL = "http://127.0.0.1:11434/api/chat"
MODEL = "deepseek-r1:1.5b"

messages = [
    {"role": "user", "content": "用一句话介绍你自己"}
]

payload = {
    "model": MODEL,
    "messages": messages,
    "stream": False,
    "options": {"temperature": 0.6, "num_ctx": 4096},
}

req = urllib.request.Request(
    URL,
    data=json.dumps(payload).encode("utf-8"),
    headers={"Content-Type": "application/json"},
    method="POST",
)
with urllib.request.urlopen(req, timeout=180) as resp:
    result = json.loads(resp.read().decode("utf-8"))

print("回复:", result["message"]["content"])
print("耗时: %.1f 秒" % (result.get("total_duration", 0) / 1e9))
```

多轮对话版本——把 `messages` 持续追加即可：

```python
import json
import urllib.request

URL = "http://127.0.0.1:11434/api/chat"
MODEL = "deepseek-r1:1.5b"
history = []

def ask(question):
    history.append({"role": "user", "content": question})
    payload = {"model": MODEL, "messages": history, "stream": False}
    req = urllib.request.Request(
        URL,
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=180) as resp:
        reply = json.loads(resp.read().decode("utf-8"))["message"]["content"]
    history.append({"role": "assistant", "content": reply})
    return reply

print(ask("我叫小明"))
print(ask("我叫什么名字？"))
```

---

## 7. 对接 Omni 项目（重点）

项目里的 `OllamaChatBackend` 用的就是 **`/api/chat`**，默认地址 `http://localhost:11434/api/chat`，和本节第 1 条完全一致。项目发出的请求体长这样：

```json
{
  "model": "deepseek-r1:1.5b",
  "messages": [{"role": "user", "content": "问题"}],
  "stream": false,
  "options": {"temperature": 0.7}
}
```

**关键提醒**：Omni 前端模型下拉框默认选 `deepseek-r1:7b`，本机只装了 `1.5b`，必须手动切成 `deepseek-r1:1.5b`，否则报模型不存在。

项目对外接口（Omni 服务起来后）：

```bash
curl -s http://localhost:8080/agent/api/chat -d "{
  \"backend\": \"ollama\",
  \"model\": \"deepseek-r1:1.5b\",
  \"question\": \"你好\",
  \"temperature\": 0.7
}"
```

配置位置：`{项目目录}/resources/others/system-params.json`，关键项：

```json
{
  "ai.backend.default": "ollama",
  "ollama.api.url": "http://localhost:11434/api/chat"
}
```

---

## 8. 常用管理命令

```bash
# 列出模型
curl -s http://127.0.0.1:11434/api/tags

# 查看模型详情
curl -s http://127.0.0.1:11434/api/show -d "{\"name\":\"deepseek-r1:1.5b\"}"

# 拉新模型
curl -s http://127.0.0.1:11434/api/pull -d "{\"name\":\"qwen2.5:1.5b\"}"

# 停止当前模型释放内存
curl -s http://127.0.0.1:11434/api/generate -d "{\"model\":\"deepseek-r1:1.5b\",\"prompt\":\"\",\"keep_alive\":0}"

# 健康检查（返回 "Ollama is running"）
curl -s http://127.0.0.1:11434/
```

命令行方式（用包装脚本）：

```bash
cd /d/ollama-app
./ollama.cmd list                          # 列模型
./ollama.cmd run deepseek-r1:1.5b          # 交互式对话
./ollama.cmd pull qwen2.5:1.5b             # 拉模型
```

---

## 9. 常见问题

| 现象 | 原因 | 解决 |
|---|---|---|
| `Connection refused` | 服务没启动 | 双击 `start-server.cmd` |
| `model not found` | 模型名写错或没装 | 用 `/api/tags` 确认，必须是 `deepseek-r1:1.5b` |
| 响应很慢 | 纯 CPU 推理 + 冷启动 | 首次加载约 8~10 秒，属正常 |
| 中文乱码 | 终端编码 | Git Bash 一般正常；PowerShell 用 `chcp 65001` |
| 内存爆 / 卡顿 | 并发或多个模型同时加载 | 只留一个模型，`OLLAMA_NUM_PARALLEL=1` |
| 输出被截断 | 达到 `num_predict` 上限 | 调大 `num_predict` |

---

## 10. 一句话速查

```bash
curl -s http://127.0.0.1:11434/api/chat -d "{\"model\":\"deepseek-r1:1.5b\",\"messages\":[{\"role\":\"user\",\"content\":\"你好\"}],\"stream\":false}"
```
