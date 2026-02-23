package org.xiaobuding.backed.dto;

public class MessageRequest {

    private Long receiverId;
    private String content;
    private String messageType;
    private String encryptedKeyForReceiver;
    private String encryptedKeyForSender;
    private String fileUrl;
    private String fileName;

    // Getters and Setters
    public Long getReceiverId() { return receiverId; }
    public void setReceiverId(Long receiverId) { this.receiverId = receiverId; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getMessageType() { return messageType; }
    public void setMessageType(String messageType) { this.messageType = messageType; }

    public String getEncryptedKeyForReceiver() { return encryptedKeyForReceiver; }
    public void setEncryptedKeyForReceiver(String encryptedKeyForReceiver) { this.encryptedKeyForReceiver = encryptedKeyForReceiver; }

    public String getEncryptedKeyForSender() { return encryptedKeyForSender; }
    public void setEncryptedKeyForSender(String encryptedKeyForSender) { this.encryptedKeyForSender = encryptedKeyForSender; }

    public String getFileUrl() { return fileUrl; }
    public void setFileUrl(String fileUrl) { this.fileUrl = fileUrl; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
}
