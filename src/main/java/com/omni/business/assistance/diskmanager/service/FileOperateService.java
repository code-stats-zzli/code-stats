package com.omni.business.assistance.diskmanager.service;

import com.omni.framework.spring.annotation.Service;
import com.omni.framework.util.JsonUtil;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 文件操作服务：下载（单文件/批量 zip）与删除（进隔离区，可恢复）。
 * <p>安全策略：
 * - 删除绝不做物理删除，而是移动到项目 tmp/.diskmanager-trash/<批次>/；
 * - 每批生成 manifest.json 记录原路径，支持一键恢复；
 * - 系统目录、个人目录根、项目自身、隔离区禁止操作；
 * - 单批上限 100 项。</p>
 */
@Service
public class FileOperateService {

    /** 删除批次：移动到隔离区，返回清单 */
    public Map<String, Object> moveToTrash(List<String> rawPaths) {
        List<Path> paths = PathSafety.collectPaths(rawPaths);
        Path trashRoot = PathSafety.trashRoot();
        String batchId = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS").format(new Date());
        Path batchDir = trashRoot.resolve(batchId);
        List<Map<String, Object>> moved = new ArrayList<>();
        List<String> failed = new ArrayList<>();

        try {
            Files.createDirectories(batchDir);
        } catch (IOException e) {
            throw new RuntimeException("创建隔离区失败: " + e.getMessage());
        }

        int index = 0;
        for (Path p : paths) {
            index++;
            if (!Files.exists(p)) { failed.add("不存在: " + p); continue; }
            try {
                String safeName = String.format(Locale.ROOT, "%03d_", index) + sanitize(p.getFileName().toString());
                Path dest = batchDir.resolve(safeName);
                int dup = 1;
                while (Files.exists(dest)) {
                    dest = batchDir.resolve(String.format(Locale.ROOT, "%03d_%d_", index, dup++) + sanitize(p.getFileName().toString()));
                }
                Files.move(p, dest, StandardCopyOption.REPLACE_EXISTING);

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("originalPath", p.toString());
                item.put("trashPath", dest.toString());
                item.put("size", Files.isRegularFile(dest) ? Files.size(dest) : 0);
                moved.add(item);
            } catch (Exception e) {
                failed.add("移动失败 " + p + ": " + brief(e));
            }
        }

        // 写 manifest（记录原路径 → 隔离区路径），供恢复使用
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("batchId", batchId);
        manifest.put("time", new Date().toString());
        manifest.put("items", moved);
        try {
            Files.write(batchDir.resolve("manifest.json"),
                    JsonUtil.toJson(manifest).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            failed.add("写入恢复清单失败: " + e.getMessage());
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", failed.isEmpty());
        resp.put("batchId", batchId);
        resp.put("movedCount", moved.size());
        resp.put("moved", moved);
        resp.put("failed", failed);
        resp.put("message", "已将 " + moved.size() + " 项移入隔离区（可恢复），失败 " + failed.size() + " 项");
        return resp;
    }

    /** 恢复指定批次（或全部）到原路径 */
    public Map<String, Object> restore(String batchId) {
        Path trashRoot = PathSafety.trashRoot();
        List<Path> batches = new ArrayList<>();
        if (batchId != null && !batchId.trim().isEmpty()) {
            Path b = trashRoot.resolve(batchId).normalize();
            if (!b.startsWith(trashRoot) || !Files.isDirectory(b)) throw new IllegalArgumentException("批次不存在: " + batchId);
            batches.add(b);
        } else {
            if (!Files.isDirectory(trashRoot)) return resp(true, 0, 0, "隔离区为空");
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(trashRoot)) {
                for (Path b : ds) if (Files.isDirectory(b)) batches.add(b);
            } catch (IOException e) {
                throw new RuntimeException("读取隔离区失败: " + e.getMessage());
            }
        }

        int ok = 0, fail = 0;
        List<String> errors = new ArrayList<>();
        for (Path batch : batches) {
            Path mf = batch.resolve("manifest.json");
            if (!Files.exists(mf)) { continue; }
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = JsonUtil.parseJson(new String(Files.readAllBytes(mf), StandardCharsets.UTF_8));
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> items = (List<Map<String, Object>>) m.get("items");
                if (items == null) continue;
                for (Map<String, Object> item : items) {
                    String orig = String.valueOf(item.get("originalPath"));
                    String trashed = String.valueOf(item.get("trashPath"));
                    try {
                        Path src = Paths.get(trashed);
                        Path dst = Paths.get(orig).toAbsolutePath().normalize();
                        if (!Files.exists(src)) { fail++; errors.add("隔离文件丢失: " + trashed); continue; }
                        Files.createDirectories(dst.getParent());
                        Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
                        ok++;
                    } catch (Exception e) {
                        fail++;
                        errors.add("恢复失败 " + orig + ": " + brief(e));
                    }
                }
                if (fail == 0 || ok > 0) Files.deleteIfExists(mf);
                // 恢复后批次目录若已空，一并清理，避免隔离区残留“0 项”批次
                deleteIfEmpty(batch);
            } catch (Exception e) {
                fail++;
                errors.add("读取批次失败 " + batch.getFileName() + ": " + brief(e));
            }
        }
        Map<String, Object> resp = resp(fail == 0, ok, fail, "恢复完成：成功 " + ok + " 项，失败 " + fail + " 项");
        resp.put("errors", errors);
        return resp;
    }

    /**
     * 彻底清除隔离区：物理删除指定批次（batchId 为空则全部）。
     * <p>安全约束：
     * - 只能删除 trashRoot 直属子目录，解析后必须仍以 trashRoot 开头；
     * - 通过 Files.isSameFile 排除符号链接指向外部的伪装目录；
     * - 不跟随目录内符号链接，walkFileTree 遇链接仅删除链接本身。</p>
     */
    public Map<String, Object> purge(String batchId) {
        Path trashRoot = PathSafety.trashRoot();
        List<Path> targets = new ArrayList<>();
        try {
            if (batchId != null && !batchId.trim().isEmpty()) {
                Path b = trashRoot.resolve(batchId.trim()).normalize();
                if (!b.startsWith(trashRoot) || b.equals(trashRoot)) {
                    throw new IllegalArgumentException("非法批次: " + batchId);
                }
                if (!Files.isDirectory(b)) throw new IllegalArgumentException("批次不存在: " + batchId);
                targets.add(b);
            } else {
                if (!Files.isDirectory(trashRoot)) return resp(true, 0, 0, "隔离区为空");
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(trashRoot)) {
                    for (Path b : ds) if (Files.isDirectory(b)) targets.add(b);
                }
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("读取隔离区失败: " + e.getMessage());
        }

        int ok = 0, fail = 0, removedFiles = 0;
        List<String> errors = new ArrayList<>();
        for (Path batch : targets) {
            try {
                // 符号链接防护：链接目录不删除，避免误伤外部目标
                if (Files.isSymbolicLink(batch)) {
                    fail++;
                    errors.add("跳过符号链接批次: " + batch.getFileName());
                    continue;
                }
                final int[] counted = {0};
                Files.walkFileTree(batch, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        Files.deleteIfExists(file);
                        counted[0]++;
                        return FileVisitResult.CONTINUE;
                    }
                    @Override
                    public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                        if (exc != null) throw exc;
                        Files.deleteIfExists(dir);
                        return FileVisitResult.CONTINUE;
                    }
                });
                removedFiles += counted[0];
                ok++;
            } catch (Exception e) {
                fail++;
                errors.add("清除失败 " + batch.getFileName() + ": " + brief(e));
            }
        }
        Map<String, Object> resp = resp(fail == 0, ok, fail,
                "已彻底清除 " + ok + " 个批次（" + removedFiles + " 个文件），失败 " + fail + " 个批次；此操作不可恢复");
        resp.put("removedFiles", removedFiles);
        resp.put("errors", errors);
        return resp;
    }

    /** 列出隔离区批次 */
    public Map<String, Object> listTrash() {
        Path trashRoot = PathSafety.trashRoot();
        List<Map<String, Object>> batches = new ArrayList<>();
        if (!Files.isDirectory(trashRoot)) {
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("batches", batches);
            return resp;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(trashRoot)) {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            for (Path b : ds) {
                if (!Files.isDirectory(b)) continue;
                Path mf = b.resolve("manifest.json");
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("batchId", b.getFileName().toString());
                info.put("time", fmt.format(new Date(Files.getLastModifiedTime(b).toMillis())));
                int count = 0;
                if (Files.exists(mf)) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = JsonUtil.parseJson(new String(Files.readAllBytes(mf), StandardCharsets.UTF_8));
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> items = (List<Map<String, Object>>) m.get("items");
                    count = items == null ? 0 : items.size();
                }
                // 已恢复/空批次不再展示
                if (count == 0) { deleteIfEmpty(b); continue; }
                info.put("count", count);
                batches.add(info);
            }
        } catch (IOException e) {
            throw new RuntimeException("读取隔离区失败: " + e.getMessage());
        }
        batches.sort((a, b) -> String.valueOf(b.get("batchId")).compareTo(String.valueOf(a.get("batchId"))));
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("batches", batches);
        return resp;
    }

    /** 批量下载：打包为 zip 返回字节（由控制器用 sendStatic 发送，保证 HTTP 头正确） */
    public byte[] downloadZip(List<String> rawPaths) throws IOException {
        List<Path> paths = PathSafety.collectReadablePaths(rawPaths);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            Set<String> usedNames = new HashSet<>();
            for (Path p : paths) {
                if (!Files.exists(p)) continue;
                String entryName = buildEntryName(p, usedNames);
                if (Files.isDirectory(p)) {
                    try (java.util.stream.Stream<Path> walk = Files.walk(p)) {
                        List<Path> files = walk.filter(Files::isRegularFile).collect(java.util.stream.Collectors.toList());
                        for (Path f : files) {
                            String rel = entryName + "/" + p.relativize(f).toString().replace('\\', '/');
                            addZipEntry(zos, f, rel);
                        }
                    }
                } else {
                    addZipEntry(zos, p, entryName);
                }
            }
        }
        return out.toByteArray();
    }

    private void addZipEntry(ZipOutputStream zos, Path file, String name) throws IOException {
        try {
            zos.putNextEntry(new ZipEntry(name));
            Files.copy(file, zos);
            zos.closeEntry();
        } catch (FileAlreadyExistsException ignored) {
            // 同名跳过
        }
    }

    private String buildEntryName(Path p, Set<String> used) {
        String base = p.getFileName() == null ? "root" : p.getFileName().toString();
        String name = base;
        int i = 1;
        while (used.contains(name)) name = i++ + "_" + base;
        used.add(name);
        return name;
    }

    private String sanitize(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    /** 目录为空时删除（恢复完成后清理批次目录，失败忽略） */
    private void deleteIfEmpty(Path dir) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            if (!ds.iterator().hasNext()) Files.deleteIfExists(dir);
        } catch (Exception ignored) {
        }
    }

    private String brief(Exception e) {
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : (m.length() > 80 ? m.substring(0, 80) : m);
    }

    private Map<String, Object> resp(boolean ok, int success, int fail, String msg) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", ok);
        resp.put("successCount", success);
        resp.put("failCount", fail);
        resp.put("message", msg);
        return resp;
    }
}
