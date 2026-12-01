package com.omni.business.assistance.transfer.service;

import com.omni.framework.spring.annotation.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * zip 打包 / 加密 / 分卷 / 合并。
 * <p>说明：
 * <ul>
 *   <li>加密采用 ZIP 传统加密（ZipCrypto），Windows 资源管理器、7-Zip、WinRAR 均可直接输入密码解压；</li>
 *   <li>分卷采用字节切片，命名 {@code xxx.zip.001}、{@code xxx.zip.002}，可通过 {@link #merge} 无损合并；</li>
 *   <li>为保证兼容性，压缩使用 deflate + 本地文件头写入真实 CRC/大小。</li>
 * </ul></p>
 */
@Service
public class ZipPackService {

    private static final int LOCAL_SIG = 0x04034b50;
    private static final int CENTRAL_SIG = 0x02014b50;
    private static final int END_SIG = 0x06054b50;
    private static final int FLAG_ENCRYPTED = 0x0001;
    private static final int FLAG_UTF8 = 0x0800;
    private static final int METHOD_DEFLATE = 8;
    private static final long MAX_ZIP32 = 0xF0000000L;

    /** 单文件打包为 zip；password 非空则加密 */
    public Path zip(Path file, Path outDir, String password) throws IOException {
        Files.createDirectories(outDir);
        String baseName = file.getFileName().toString();
        Path zipFile = unique(outDir.resolve(baseName + ".zip"));

        long crc, uncompressed, compressed;
        Path deflated = Files.createTempFile("dm-deflate-", ".bin");
        try {
            // 第一遍：CRC + 原始大小
            CRC32 crc32 = new CRC32();
            byte[] buf = new byte[64 * 1024];
            try (InputStream in = Files.newInputStream(file)) {
                int n;
                while ((n = in.read(buf)) > 0) crc32.update(buf, 0, n);
            }
            crc = crc32.getValue();
            uncompressed = Files.size(file);
            if (uncompressed > MAX_ZIP32) throw new IOException("文件过大，暂不支持超过 4GB 的单文件: " + baseName);

            // 第二遍：deflate 到临时文件，得到压缩后大小
            try (InputStream in = Files.newInputStream(file);
                 OutputStream fo = new BufferedOutputStream(Files.newOutputStream(deflated), 64 * 1024);
                 DeflaterOutputStream dos = new DeflaterOutputStream(fo,
                         new Deflater(Deflater.DEFAULT_COMPRESSION, true), 64 * 1024)) {
                int n;
                while ((n = in.read(buf)) > 0) dos.write(buf, 0, n);
            }
            compressed = Files.size(deflated);
            if (compressed > MAX_ZIP32) throw new IOException("压缩后体积过大: " + baseName);

            boolean encrypted = password != null && !password.isEmpty();
            int flags = FLAG_UTF8 | (encrypted ? FLAG_ENCRYPTED : 0);
            byte[] nameBytes = baseName.getBytes(StandardCharsets.UTF_8);
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(Files.getLastModifiedTime(file).toMillis());
            int dosTime = (cal.get(Calendar.HOUR_OF_DAY) << 11)
                    | (cal.get(Calendar.MINUTE) << 5) | (cal.get(Calendar.SECOND) / 2);
            int dosDate = ((cal.get(Calendar.YEAR) - 1980) << 9)
                    | ((cal.get(Calendar.MONTH) + 1) << 5) | cal.get(Calendar.DAY_OF_MONTH);

            long offset;
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(zipFile), 64 * 1024)) {
                CountingOutputStream counter = new CountingOutputStream(out);
                offset = 0;

                // 本地文件头
                writeInt(counter, LOCAL_SIG);
                writeShort(counter, 20);
                writeShort(counter, flags);
                writeShort(counter, METHOD_DEFLATE);
                writeShort(counter, dosTime);
                writeShort(counter, dosDate);
                writeInt(counter, (int) crc);
                writeInt(counter, (int) compressed);
                writeInt(counter, (int) uncompressed);
                writeShort(counter, nameBytes.length);
                writeShort(counter, 0);
                counter.write(nameBytes);

                // 加密头 + 数据
                if (encrypted) {
                    ZipCrypto crypto = new ZipCrypto(password);
                    byte[] header = new byte[12];
                    for (int i = 0; i < 12; i++) header[i] = (byte) (Math.random() * 256);
                    header[2] = (byte) ((crc >>> 24) & 0xFF);
                    byte[] encHeader = new byte[12];
                    for (int i = 0; i < 12; i++) encHeader[i] = (byte) crypto.encrypt(header[i] & 0xFF);
                    counter.write(encHeader);
                    try (InputStream din = new BufferedInputStream(Files.newInputStream(deflated), 64 * 1024)) {
                        byte[] enc = new byte[64 * 1024];
                        int n;
                        while ((n = din.read(buf)) > 0) {
                            for (int i = 0; i < n; i++) enc[i] = (byte) crypto.encrypt(buf[i] & 0xFF);
                            counter.write(enc, 0, n);
                        }
                    }
                } else {
                    Files.copy(deflated, counter);
                }
                long cdOffset = counter.count;

                // 中央目录
                writeInt(counter, CENTRAL_SIG);
                writeShort(counter, 20);
                writeShort(counter, 20);
                writeShort(counter, flags);
                writeShort(counter, METHOD_DEFLATE);
                writeShort(counter, dosTime);
                writeShort(counter, dosDate);
                writeInt(counter, (int) crc);
                writeInt(counter, (int) compressed);
                writeInt(counter, (int) uncompressed);
                writeShort(counter, nameBytes.length);
                writeShort(counter, 0);
                writeShort(counter, 0);
                writeShort(counter, 0);
                writeShort(counter, 0);
                writeInt(counter, 0);
                writeInt(counter, (int) offset);
                counter.write(nameBytes);
                long cdSize = counter.count - cdOffset;

                // 结束记录
                writeInt(counter, END_SIG);
                writeShort(counter, 0);
                writeShort(counter, 0);
                writeShort(counter, 1);
                writeShort(counter, 1);
                writeInt(counter, (int) cdSize);
                writeInt(counter, (int) cdOffset);
                writeShort(counter, 0);
                counter.flush();
            }
        } finally {
            Files.deleteIfExists(deflated);
        }
        return zipFile;
    }

    /** 按 partSizeBytes 切片；返回分卷列表（原文件在分卷后删除） */
    public List<Path> split(Path file, long partSizeBytes) throws IOException {
        List<Path> parts = new ArrayList<>();
        if (partSizeBytes <= 0 || Files.size(file) <= partSizeBytes) {
            parts.add(file);
            return parts;
        }
        String name = file.getFileName().toString();
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file), 128 * 1024)) {
            byte[] buf = new byte[128 * 1024];
            int index = 1;
            while (true) {
                Path part = file.resolveSibling(name + String.format(".%03d", index));
                long remaining = partSizeBytes;
                boolean any = false;
                try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(part), 128 * 1024)) {
                    while (remaining > 0) {
                        int want = (int) Math.min(buf.length, remaining);
                        int n = in.read(buf, 0, want);
                        if (n < 0) break;
                        out.write(buf, 0, n);
                        remaining -= n;
                        any = true;
                    }
                }
                if (!any) {
                    Files.deleteIfExists(part);
                    break;
                }
                parts.add(part);
                index++;
            }
        }
        Files.deleteIfExists(file);
        return parts;
    }

    /** 合并分卷为单个文件（按 .001/.002… 顺序） */
    public Path merge(List<Path> parts, Path outDir) throws IOException {
        if (parts == null || parts.isEmpty()) throw new IOException("没有可合并的分卷");
        if (parts.size() == 1) return parts.get(0);
        List<Path> sorted = new ArrayList<>(parts);
        sorted.sort((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()));
        String name = sorted.get(0).getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        Path out = unique(outDir.resolve(name));
        try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(out), 128 * 1024)) {
            for (Path p : sorted) {
                Files.copy(p, os);
            }
        }
        return out;
    }

    /** 是否为分卷文件 */
    public boolean isPart(Path p) {
        return p.getFileName().toString().matches(".*\\.\\d{3}$");
    }

    private Path unique(Path p) {
        if (!Files.exists(p)) return p;
        String name = p.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int i = 1;
        Path candidate;
        do {
            candidate = p.resolveSibling(base + "-" + i + ext);
            i++;
        } while (Files.exists(candidate));
        return candidate;
    }

    private void writeInt(OutputStream out, int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private void writeShort(OutputStream out, int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    /** 带计数的输出流，用于记录中央目录偏移 */
    private static class CountingOutputStream extends FilterOutputStream {
        long count;
        CountingOutputStream(OutputStream out) { super(out); }
        @Override public void write(int b) throws IOException { out.write(b); count++; }
        @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); count += len; }
    }

    /** ZIP 传统加密（ZipCrypto） */
    static class ZipCrypto {
        private static final int[] TABLE = new int[256];
        static {
            for (int i = 0; i < 256; i++) {
                int c = i;
                for (int j = 0; j < 8; j++) c = ((c & 1) != 0) ? ((c >>> 1) ^ 0xEDB88320) : (c >>> 1);
                TABLE[i] = c;
            }
        }
        private int k0 = 0x12345678, k1 = 0x23456789, k2 = 0x34567890;

        ZipCrypto(String password) {
            for (byte b : password.getBytes(StandardCharsets.UTF_8)) update(b & 0xFF);
        }

        private void update(int b) {
            k0 = (k0 >>> 8) ^ TABLE[(k0 ^ b) & 0xFF];
            k1 = (k1 + (k0 & 0xFF)) * 134775813 + 1;
            k2 = (k2 >>> 8) ^ TABLE[(k2 ^ (k1 >>> 24)) & 0xFF];
        }

        int encrypt(int plain) {
            int t = (k2 | 2) & 0xFFFF;
            int c = plain ^ (((t * (t ^ 1)) >>> 8) & 0xFF);
            update(plain);
            return c & 0xFF;
        }
    }
}
