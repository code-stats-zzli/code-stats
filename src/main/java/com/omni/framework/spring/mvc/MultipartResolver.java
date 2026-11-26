package com.omni.framework.spring.mvc;

import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

public class MultipartResolver implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(MultipartResolver.class);

    private static final int CONTENT_BUFFER = 8192;
    private final BufferedInputStream inputStream;
    private final byte[] boundary;
    private final Map<String, String> textFields = new HashMap<>();
    private final Map<String, FileItem> fileFields = new HashMap<>();
    private boolean closed = false;

    public MultipartResolver(String contentType, InputStream inputStream) throws IOException {
        this.inputStream = new BufferedInputStream(inputStream, CONTENT_BUFFER * 2);
        String boundaryStr = extractBoundary(contentType);
        if (boundaryStr == null || boundaryStr.isBlank()) {
            throw new IllegalArgumentException("缺少 boundary");
        }
        this.boundary = ("--" + boundaryStr).getBytes(StandardCharsets.US_ASCII);
        BoundaryFinder finder = new BoundaryFinder(this.inputStream, this.boundary);
        parse(finder);

        log.info("Multipart 解析完成: 文本字段={}, 文件字段={}, 文件详情={}",
                textFields.keySet(),
                fileFields.keySet(),
                fileFields.entrySet().stream()
                        .map(e -> e.getKey() + "(" + e.getValue().getFileName()
                                + ", " + e.getValue().getSize() + "B)")
                        .collect(Collectors.toList()));
    }

    private String extractBoundary(String contentType) {
        if (contentType == null || !contentType.startsWith("multipart/form-data")) return null;
        for (String part : contentType.split(";")) {
            part = part.trim();
            if (part.startsWith("boundary=")) {
                String val = part.substring(9).trim();
                if (val.startsWith("\"") && val.endsWith("\"")) val = val.substring(1, val.length() - 1);
                return val;
            }
        }
        return null;
    }

    private void parse(BoundaryFinder finder) throws IOException {
        if (!finder.findBoundary()) throw new IOException("找不到起始边界");
        int partCount = 0;
        while (true) {
            if (finder.isClosingBoundary()) break;
            partCount++;
            Map<String, String> headers = readPartHeaders(finder);
            if (headers == null || headers.isEmpty()) break;

            String dis = headers.get("content-disposition");
            if (dis == null) {
                if (!finder.findBoundary()) break;
                continue;
            }

            String name = extractHeaderValue(dis, "name");
            if (name == null || name.isBlank()) {
                if (!finder.findBoundary()) break;
                continue;
            }

            String filename = extractHeaderValue(dis, "filename");
            if (filename != null) {
                Path path = readFileContent(finder);
                long size = Files.size(path);
                fileFields.put(name, new FileItem(name, filename,
                        headers.getOrDefault("content-type", "application/octet-stream"),
                        size, path));
                log.debug("Multipart 文件字段: name={}, filename={}, size={}B", name, filename, size);
            } else {
                String text = readTextContent(finder);
                textFields.put(name, text);
                log.debug("Multipart 文本字段: name={}, length={}", name, text.length());
            }

            boolean found = finder.findBoundary();
            if (!found) break;
            if (finder.isClosingBoundary()) break;
        }
        log.debug("Multipart 解析结束，共 {} 个 part", partCount);
    }

    /**
     * 读 part 头，用 ISO-8859-1 解码保留原始字节（后续按需按 UTF-8 还原）。
     * key 转小写，value 保持原样。
     */
    private Map<String, String> readPartHeaders(BoundaryFinder finder) throws IOException {
        Map<String, String> headers = new HashMap<>();
        while (true) {
            String line = readLine(finder);
            if (line == null) return headers.isEmpty() ? null : headers;
            if (line.isEmpty()) break;
            int colon = line.indexOf(':');
            if (colon > 0) {
                String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String value = line.substring(colon + 1).trim();
                headers.put(key, value);
            }
        }
        return headers;
    }

    /**
     * 用 ISO-8859-1 读行：保证原始字节 1:1 映射到 char，避免中文被替换为 ?
     *
     * <p>★ 修复：直接在 BoundaryFinder 的主 buffer 上逐字节读，不再经过 8192 字节
     * 中间 buffer + unread()。旧实现在行跨中间 buffer 边界时，unread() 会把读出的
     * 剩余字节写回主 buffer 开头并把 limit 重置为 remain，从而丢失主 buffer 中
     * pos 之后尚未消费的整段数据（实测约 8KB），导致上传的二进制文件被截断，
     * 表现为 PDFBox "unexpected EOF - expected len X - actual len Y"。</p>
     *
     * <p>part 头通常只有几百字节，逐字节读的性能开销可忽略。</p>
     */
    private String readLine(BoundaryFinder finder) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(256);
        while (true) {
            int b = finder.readByte();
            if (b == -1) {
                return baos.size() == 0 ? null : baos.toString(StandardCharsets.ISO_8859_1);
            }
            if (b == '\n') {
                String line = baos.toString(StandardCharsets.ISO_8859_1);
                return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            }
            baos.write(b);
        }
    }

    /**
     * ★ 修复点：读取文件二进制内容。
     *
     * <p>标准 multipart 中，part 内容后紧跟 {@code \r\n--boundary}。
     * {@code findBoundaryInBuffer()} 返回的是 {@code --boundary} 起始位置，
     * 所以写入的 {@code offset} 字节里<b>包含了末尾的 {@code \r\n}</b>，
     * 这是分隔符，不属于文件内容。</p>
     *
     * <p>原实现直接写入 {@code offset} 字节，导致每个上传的二进制文件
     * （JAR/ZIP/图片等）末尾都多 2 字节 {@code \r\n}，
     * 文件 SHA256 与原文件不同，表现为"文件损坏"。</p>
     *
     * <p>本修复在找到 boundary 后，回退 2 字节（兼容 {@code \r\n} 和
     * 部分实现的 {@code \n}），与 {@link #readTextContent} 的截断逻辑保持一致。</p>
     */
    /**
     * ★ 读取文件二进制内容（跨 buffer 边界安全版）。
     *
     * <p>核心算法：逐块读，每块只在"已缓冲数据 + 尾部保留的 boundary 前缀"中查找 boundary。
     * 找到 boundary 后：
     * ① 写出 boundary 之前的内容，并去掉紧跟其前的 {@code \r\n}（multipart 分隔符，不属于文件）；
     * ② 把从 boundary 起点开始的剩余字节回灌给 finder，由 parse() 后续的 findBoundary() 正常消费。</p>
     *
     * <p>旧实现用 findBoundaryInBuffer() 只在同一 buffer 内匹配，boundary 恰好跨越 16KB
     * buffer 边界时匹配不到，会把 boundary 前缀字节误写进文件（实测多出 45 字节），
     * 造成二进制损坏。本实现保留尾部 boundary.length-1 字节到下一段，彻底解决跨块问题，
     * 对任意文件大小、任意 boundary 长度都字节安全。</p>
     */
    private Path readFileContent(BoundaryFinder finder) throws IOException {
        Path tmp = Files.createTempFile("upload_", ".tmp");
        try (BufferedOutputStream out = new BufferedOutputStream(Files.newOutputStream(tmp))) {
            writeUntilBoundary(finder, out);
            return tmp;
        } catch (Exception e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
    }

    private String readTextContent(BoundaryFinder finder) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        writeUntilBoundary(finder, baos);
        String text = baos.toString(StandardCharsets.UTF_8);
        if (text.endsWith("\r\n")) text = text.substring(0, text.length() - 2);
        else if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
        return text;
    }

    /**
     * 从 finder 持续读出字节写入 out，直到遇到 boundary 的起始位置。
     * 遇到 boundary 时回灌剩余字节，退出；文件结束（无 boundary）时正常收尾。
     */
    private void writeUntilBoundary(BoundaryFinder finder, OutputStream out) throws IOException {
        byte[] carry = new byte[0];
        int blen = boundary.length;
        while (true) {
            byte[] chunk = finder.readChunk();
            if (chunk == null || chunk.length == 0) {
                // 流结束：把残留尾部原样写出（正常 multipart 会以 boundary 结束，此处仅兜底）
                if (carry.length > 0) out.write(carry);
                break;
            }
            byte[] data = carry.length == 0 ? chunk : concat(carry, chunk);
            int idx = findBoundaryAt(data, 0);
            if (idx >= 0) {
                // 写出 boundary 之前的内容，排除分隔符 \r\n / \n
                int writeLen = idx;
                if (writeLen >= 2 && data[writeLen - 2] == '\r' && data[writeLen - 1] == '\n') {
                    writeLen -= 2;
                } else if (writeLen >= 1 && data[writeLen - 1] == '\n') {
                    writeLen -= 1;
                }
                if (writeLen > 0) out.write(data, 0, writeLen);
                // 回灌从 boundary 起点开始的字节，交给 parse() 的 findBoundary() 消费
                finder.pushback(data, idx, data.length - idx);
                break;
            }
            // 未找到：写出安全部分，保留尾部 blen-1 字节作为下一轮的 boundary 前缀候选
            int keep = Math.min(blen - 1, data.length);
            int flush = data.length - keep;
            if (flush > 0) out.write(data, 0, flush);
            carry = Arrays.copyOfRange(data, flush, data.length);
        }
    }

    /** 在 data[from..] 中查找完整 boundary，返回相对 data 的下标，找不到返回 -1 */
    private int findBoundaryAt(byte[] data, int from) {
        outer:
        for (int i = from; i <= data.length - boundary.length; i++) {
            for (int j = 0; j < boundary.length; j++) {
                if (data[i + j] != boundary[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /**
     * 从 content-disposition 中提取参数（支持 RFC 5987 编码 filename*=UTF-8''xxx）。
     * 注意：绝不 lowercase 整个 header（会破坏 UTF-8 字节），只 lowercase key 部分。
     */
    private String extractHeaderValue(String header, String paramName) {
        if (header == null) return null;

        List<String> parts = splitParams(header);
        String lowerParam = paramName.toLowerCase(Locale.ROOT);

        // 1) 优先 RFC 5987: filename*=UTF-8''%E4%B8%AD.png
        for (String part : parts) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq <= 0) continue;
            String key = trimmed.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            if (!key.equals(lowerParam + "*")) continue;
            String val = trimmed.substring(eq + 1).trim();
            return parseRfc5987Value(val);
        }

        // 2) 标准格式 filename="xxx"，用 UTF-8 还原原始字节
        for (String part : parts) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq <= 0) continue;
            String key = trimmed.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            if (!key.equals(lowerParam)) continue;
            String val = trimmed.substring(eq + 1).trim();
            if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) {
                val = val.substring(1, val.length() - 1);
            }
            return decodeIfUtf8(val);
        }
        return null;
    }

    /**
     * 按分号拆分，但要忽略引号内的分号
     */
    private List<String> splitParams(String header) {
        List<String> result = new ArrayList<>();
        boolean inQuote = false;
        int start = 0;
        for (int i = 0; i < header.length(); i++) {
            char c = header.charAt(i);
            if (c == '"') {
                inQuote = !inQuote;
            } else if (c == ';' && !inQuote) {
                result.add(header.substring(start, i));
                start = i + 1;
            }
        }
        result.add(header.substring(start));
        return result;
    }

    /**
     * 解析 RFC 5987: UTF-8''%E4%B8%AD.png
     */
    private String parseRfc5987Value(String val) {
        if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) {
            val = val.substring(1, val.length() - 1);
        }
        int quoteIdx = val.indexOf("''");
        if (quoteIdx >= 0) {
            String encoded = val.substring(quoteIdx + 2);
            try {
                return URLDecoder.decode(encoded, "UTF-8");
            } catch (Exception e) {
                log.warn("RFC5987 解码失败: {}", encoded, e);
                return encoded;
            }
        }
        return val;
    }

    /**
     * 用 ISO-8859-1 读到的字符串，如果原始字节是合法 UTF-8 则还原，否则原样返回
     */
    private String decodeIfUtf8(String s) {
        if (s == null || s.isEmpty()) return s;
        try {
            byte[] raw = s.getBytes(StandardCharsets.ISO_8859_1);
            String utf8 = new String(raw, StandardCharsets.UTF_8);
            if (Arrays.equals(utf8.getBytes(StandardCharsets.UTF_8), raw)) {
                return utf8;
            }
        } catch (Exception ignored) {}
        return s;
    }

    public String getParameter(String name) { return textFields.get(name); }
    public FileItem getFileItem(String name) { return fileFields.get(name); }
    public Set<String> getParameterNames() { return textFields.keySet(); }
    public Set<String> getFileNames() { return fileFields.keySet(); }

    @Override
    public void close() {
        if (closed) return;
        fileFields.values().forEach(i -> { try { i.close(); } catch (Exception ignored) {} });
        closed = true;
    }

    // ==================== BoundaryFinder（保持不变） ====================
    private static class BoundaryFinder {
        private final InputStream input;
        private final byte[] boundary;
        private final int boundaryLen;
        private static final int BUFFER_SIZE = 16384;
        private final byte[] buffer = new byte[BUFFER_SIZE];
        private int pos = 0;
        private int limit = 0;
        private boolean lastBoundaryFound = false;
        /** 回灌缓冲：读取文件 part 时遇到 boundary，把对齐后的剩余字节放回，供 findBoundary 重新匹配。可大于 buffer，refill 会分批装载。 */
        private byte[] pushback = null;
        private int pushbackPos = 0;

        public BoundaryFinder(InputStream input, byte[] boundary) {
            this.input = input;
            this.boundary = boundary;
            this.boundaryLen = boundary.length;
        }

        /**
         * 统一补充 buffer：优先消费 pushback，其次读底层流。
         * 所有原来直接 input.read(buffer) 的地方都改走这里，保证回灌的数据能被 findBoundary/readByte 正确读取。
         */
        private int refill() throws IOException {
            if (pushback != null && pushbackPos < pushback.length) {
                int n = Math.min(buffer.length, pushback.length - pushbackPos);
                System.arraycopy(pushback, pushbackPos, buffer, 0, n);
                pushbackPos += n;
                if (pushbackPos >= pushback.length) { pushback = null; pushbackPos = 0; }
                pos = 0;
                limit = n;
                return n;
            }
            int read = input.read(buffer);
            if (read <= 0) return -1;
            pos = 0;
            limit = read;
            return read;
        }

        /** 把 data[off..off+len) 回灌到读取流最前面 */
        public void pushback(byte[] data, int off, int len) {
            if (len > 0) {
                pushback = Arrays.copyOfRange(data, off, off + len);
                pushbackPos = 0;
            }
        }

        /** 返回一段可处理的数据：优先当前 buffer 剩余，否则补充一块；返回 null 表示 EOF */
        public byte[] readChunk() throws IOException {
            int avail = limit - pos;
            if (avail > 0) {
                byte[] c = Arrays.copyOfRange(buffer, pos, limit);
                pos = limit;
                return c;
            }
            int n = refill();
            if (n <= 0) return null;
            byte[] c = Arrays.copyOf(buffer, n);
            pos = limit;
            return c;
        }

        public boolean findBoundary() throws IOException {
            if (boundaryLen == 0) return false;
            int match = 0;
            while (true) {
                if (pos >= limit) {
                    if (refill() <= 0) return false;
                }
                byte b = buffer[pos++];
                if (b == boundary[match]) {
                    match++;
                    if (match == boundaryLen) {
                        byte[] peek = new byte[4];
                        int peekLen = peekBytes(peek, 0, 4);
                        if (peekLen >= 2 && peek[0] == '-' && peek[1] == '-') {
                            pos += 2;
                            if (peekLen >= 4 && peek[2] == '\r' && peek[3] == '\n') pos += 2;
                            else if (peekLen >= 3 && peek[2] == '\n') pos += 1;
                            lastBoundaryFound = true;
                        } else if (peekLen >= 2 && peek[0] == '\r' && peek[1] == '\n') {
                            pos += 2;
                            lastBoundaryFound = false;
                        } else if (peekLen >= 1 && peek[0] == '\n') {
                            pos += 1;
                            lastBoundaryFound = false;
                        }
                        return true;
                    }
                } else {
                    if (match > 0) {
                        pos -= match;
                        match = 0;
                    }
                }
            }
        }

        private int peekBytes(byte[] dest, int off, int len) {
            int avail = Math.min(len, limit - pos);
            if (avail > 0) System.arraycopy(buffer, pos, dest, off, avail);
            return avail;
        }

        public boolean isClosingBoundary() { return lastBoundaryFound; }

        /** 从主 buffer 读单字节，耗尽时补充。readLine 专用，避免中间 buffer + unread 造成数据丢失。 */
        public int readByte() throws IOException {
            if (pos >= limit) {
                if (refill() <= 0) return -1;
            }
            return buffer[pos++] & 0xFF;
        }

        public int readBuffer(byte[] dest) throws IOException {
            if (pos >= limit) {
                if (refill() <= 0) return -1;
            }
            int cp = Math.min(dest.length, limit - pos);
            System.arraycopy(buffer, pos, dest, 0, cp);
            pos += cp;
            return cp;
        }

        public void unread(byte[] data, int off, int len) {
            if (len > 0) {
                System.arraycopy(data, off, buffer, 0, len);
                pos = 0;
                limit = len;
            }
        }

        public int findBoundaryInBuffer() {
            for (int i = pos; i <= limit - boundaryLen; i++) {
                boolean ok = true;
                for (int j = 0; j < boundaryLen; j++) {
                    if (buffer[i + j] != boundary[j]) { ok = false; break; }
                }
                if (ok) return i - pos;
            }
            return -1;
        }

        public int getPosition() { return pos; }
        public void setPosition(int pos) { this.pos = Math.max(0, Math.min(pos, limit)); }
        public byte[] getBuffer() { return buffer; }
        public int getLimit() { return limit; }
        public InputStream getInputStream() { return input; }
    }
}