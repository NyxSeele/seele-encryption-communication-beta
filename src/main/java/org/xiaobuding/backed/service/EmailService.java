package org.xiaobuding.backed.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    // 验证码缓存: email -> { code, expireTime }
    private final Map<String, CodeEntry> codeCache = new ConcurrentHashMap<>();

    public EmailService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    public void sendVerificationCode(String toEmail) {
        // 生成6位数字验证码
        String code = String.format("%06d", new Random().nextInt(1000000));

        // 存储验证码，5分钟有效
        codeCache.put(toEmail, new CodeEntry(code, System.currentTimeMillis() + 5 * 60 * 1000));

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromEmail);
        message.setTo(toEmail);
        message.setSubject("【加密通信系统】密码找回验证码");
        message.setText("您好，\n\n您的密码找回验证码为：" + code + "\n\n该验证码5分钟内有效，请尽快使用。\n\n如非本人操作，请忽略此邮件。");

        mailSender.send(message);
    }

    public boolean verifyCode(String email, String code) {
        CodeEntry entry = codeCache.get(email);
        if (entry == null) return false;
        if (System.currentTimeMillis() > entry.expireTime) {
            codeCache.remove(email);
            return false;
        }
        if (entry.code.equals(code)) {
            codeCache.remove(email); // 验证成功后移除
            return true;
        }
        return false;
    }

    private static class CodeEntry {
        String code;
        long expireTime;

        CodeEntry(String code, long expireTime) {
            this.code = code;
            this.expireTime = expireTime;
        }
    }
}
