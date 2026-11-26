package com.omni.business.assistance.transfer.service;

import com.omni.business.assistance.transfer.model.TransferConfig;
import com.omni.framework.spring.annotation.Service;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.*;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 轻量 SMTP 邮件发送（无第三方依赖）：支持 SSL / STARTTLS / AUTH LOGIN / 附件。
 * <p>用于上传模式 = EMAIL：把压缩后的文件作为附件逐个发送。</p>
 */
@Service
public class SmtpMailService {

    public void send(TransferConfig.Email cfg, String subject, String body, Path attachment) throws IOException {
        if (cfg == null) throw new IOException("未配置邮件参数");
        if (isBlank(cfg.host)) throw new IOException("未配置 SMTP 服务器");
        if (isBlank(cfg.from)) throw new IOException("未配置发件人");
        List<String> recipients = splitRecipients(cfg.to);
        if (recipients.isEmpty()) throw new IOException("未配置收件人");
        if (attachment != null && cfg.maxAttachmentMb > 0
                && Files.size(attachment) > cfg.maxAttachmentMb * 1024L * 1024L) {
            throw new IOException("附件超过 " + cfg.maxAttachmentMb + "MB 限制: " + attachment.getFileName());
        }

        int port = cfg.port > 0 ? cfg.port : (cfg.ssl ? 465 : 25);
        Socket socket = null;
        try {
            if (cfg.ssl) {
                SSLSocket ssl = (SSLSocket) SSLSocketFactory.getDefault().createSocket(cfg.host, port);
                ssl.setSoTimeout(30000);
                ssl.startHandshake();
                socket = ssl;
            } else {
                socket = new Socket(cfg.host, port);
                socket.setSoTimeout(30000);
            }
            BufferedReader in = reader(socket);
            BufferedWriter out = writer(socket);

            expect(in, 220);
            command(in, out, "EHLO code-stats", 250);

            if (!cfg.ssl && cfg.starttls) {
                command(in, out, "STARTTLS", 220);
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(socket, cfg.host, port, true);
                ssl.setUseClientMode(true);
                ssl.startHandshake();
                socket = ssl;
                in = reader(socket);
                out = writer(socket);
                command(in, out, "EHLO code-stats", 250);
            }

            if (!isBlank(cfg.username)) {
                command(in, out, "AUTH LOGIN", 334);
                command(in, out, b64(cfg.username), 334);
                command(in, out, b64(cfg.password == null ? "" : cfg.password), 235);
            }

            command(in, out, "MAIL FROM:<" + cfg.from.trim() + ">", 250);
            for (String to : recipients) {
                command(in, out, "RCPT TO:<" + to + ">", 250);
            }
            command(in, out, "DATA", 354);

            String message = buildMessage(cfg, recipients, subject, body, attachment);
            out.write(message);
            out.write("\r\n.\r\n");
            out.flush();
            expect(in, 250);

            try {
                command(in, out, "QUIT", 221);
            } catch (IOException ignored) {
            }
        } finally {
            if (socket != null) try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private String buildMessage(TransferConfig.Email cfg, List<String> recipients,
                                String subject, String body, Path attachment) throws IOException {
        String boundary = "----CodeStatsMail" + Long.toHexString(System.nanoTime());
        StringBuilder sb = new StringBuilder();
        sb.append("From: <").append(cfg.from.trim()).append(">\r\n");
        sb.append("To: ").append(String.join(", ", recipients)).append("\r\n");
        sb.append("Subject: ").append(encodeHeader(subject)).append("\r\n");
        sb.append("Date: ").append(new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).format(new Date())).append("\r\n");
        sb.append("MIME-Version: 1.0\r\n");
        sb.append("Content-Type: multipart/mixed; boundary=\"").append(boundary).append("\"\r\n");
        sb.append("\r\n");

        sb.append("--").append(boundary).append("\r\n");
        sb.append("Content-Type: text/plain; charset=UTF-8\r\n");
        sb.append("Content-Transfer-Encoding: base64\r\n\r\n");
        sb.append(b64(body == null ? "" : body)).append("\r\n");

        if (attachment != null) {
            String name = attachment.getFileName().toString();
            String ascii = name.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "_");
            if (ascii.trim().isEmpty()) ascii = "attachment.bin";
            String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8.name()).replace("+", "%20");
            sb.append("--").append(boundary).append("\r\n");
            sb.append("Content-Type: application/octet-stream; name=\"").append(ascii).append("\"\r\n");
            sb.append("Content-Transfer-Encoding: base64\r\n");
            sb.append("Content-Disposition: attachment; filename=\"").append(ascii)
                    .append("\"; filename*=UTF-8''").append(encoded).append("\r\n\r\n");
            sb.append(mimeBase64(Files.readAllBytes(attachment))).append("\r\n");
        }
        sb.append("--").append(boundary).append("--\r\n");
        return sb.toString();
    }

    private void command(BufferedReader in, BufferedWriter out, String line, int expected) throws IOException {
        out.write(line);
        out.write("\r\n");
        out.flush();
        expect(in, expected);
    }

    private void expect(BufferedReader in, int code) throws IOException {
        String line;
        int last = 0;
        while ((line = in.readLine()) != null) {
            if (line.length() >= 3) {
                try {
                    last = Integer.parseInt(line.substring(0, 3));
                } catch (NumberFormatException ignored) {
                }
            }
            if (line.length() < 4 || line.charAt(3) != '-') break;
        }
        if (last != code) {
            throw new IOException("SMTP 期望 " + code + "，实际: " + (line == null ? "连接关闭" : line));
        }
    }

    private BufferedReader reader(Socket socket) throws IOException {
        return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
    }

    private BufferedWriter writer(Socket socket) throws IOException {
        return new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    private String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private String mimeBase64(byte[] data) {
        return Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(data);
    }

    private String encodeHeader(String s) {
        String v = s == null ? "" : s;
        if (v.matches("[\\x20-\\x7E]*")) return v;
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(v.getBytes(StandardCharsets.UTF_8)) + "?=";
    }

    private List<String> splitRecipients(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null) return list;
        for (String s : raw.split("[,;\\s]+")) {
            if (!s.trim().isEmpty()) list.add(s.trim());
        }
        return list;
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
