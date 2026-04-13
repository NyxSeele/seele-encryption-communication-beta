package org.xiaobuding.backed.websocket;

public class ChatMessage {

    private Long senderId;
    private String senderUsername;
    private Long receiverId;
    private String content;
    private String messageType;
    private String encryptedKeyForReceiver;
    private String encryptedKeyForSender;
    private String fileUrl;
    private String fileName;
    private Long messageId;
    private String createdAt;
    private String sendStatus;

    public enum MessageType {
        CHAT, JOIN, LEAVE, READ
    }

    // Constructors
    public ChatMessage() {}

    public ChatMessage(Long senderId, String senderUsername, Long receiverId, String content, String messageType, String encryptedKeyForReceiver, String encryptedKeyForSender, String fileUrl, String fileName, Long messageId, String createdAt) {
        this.senderId = senderId;
        this.senderUsername = senderUsername;
        this.receiverId = receiverId;
        this.content = content;
        this.messageType = messageType;
        this.encryptedKeyForReceiver = encryptedKeyForReceiver;
        this.encryptedKeyForSender = encryptedKeyForSender;
        this.fileUrl = fileUrl;
        this.fileName = fileName;
        this.messageId = messageId;
        this.createdAt = createdAt;
    }

    // Getters and Setters
    public Long getSenderId() { return senderId; }
    public void setSenderId(Long senderId) { this.senderId = senderId; }

    public String getSenderUsername() { return senderUsername; }
    public void setSenderUsername(String senderUsername) { this.senderUsername = senderUsername; }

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

    public Long getMessageId() { return messageId; }
    public void setMessageId(Long messageId) { this.messageId = messageId; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getSendStatus() { return sendStatus; }
    public void setSendStatus(String sendStatus) { this.sendStatus = sendStatus; }
}
