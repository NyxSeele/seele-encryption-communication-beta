package org.xiaobuding.backed.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.xiaobuding.backed.entity.Message;
import org.xiaobuding.backed.entity.User;
import org.xiaobuding.backed.repository.MessageRepository;
import org.xiaobuding.backed.repository.UserRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class MessageService {

    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final UserService userService;

    public MessageService(MessageRepository messageRepository, UserRepository userRepository, UserService userService) {
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.userService = userService;
    }

    public Message saveMessage(String senderUsername, Long receiverId, String content,
                               String messageType, String encryptedKeyForReceiver,
                               String encryptedKeyForSender, String fileUrl, String fileName) {
        User sender = userService.getEntityByUsername(senderUsername);
        User receiver = userRepository.findById(receiverId)
                .orElseThrow(() -> new RuntimeException("接收者不存在"));

        Message message = new Message();
        message.setSender(sender);
        message.setReceiver(receiver);
        message.setContent(content);
        message.setMessageType(Message.MessageType.valueOf(messageType != null ? messageType : "TEXT"));
        message.setEncryptedKeyForReceiver(encryptedKeyForReceiver);
        message.setEncryptedKeyForSender(encryptedKeyForSender);
        message.setFileUrl(fileUrl);
        message.setFileName(fileName);
        message.setSendStatus(Message.SendStatus.SENT);

        return messageRepository.save(message);
    }

    public List<Message> getConversation(String username, Long friendId) {
        User user = userService.getEntityByUsername(username);
        User friend = userRepository.findById(friendId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        return messageRepository.findConversationAsc(user, friend);
    }

    public Page<Message> getConversationPaged(String username, Long friendId, int page, int size) {
        User user = userService.getEntityByUsername(username);
        User friend = userRepository.findById(friendId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        return messageRepository.findConversation(user, friend,
                PageRequest.of(page, size, Sort.by("createdAt").descending()));
    }

    @Transactional
    public void markAsRead(String receiverUsername, Long senderId) {
        User receiver = userService.getEntityByUsername(receiverUsername);
        User sender = userRepository.findById(senderId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        messageRepository.markAsRead(sender, receiver);
    }

    public long countUnread(String username) {
        User user = userService.getEntityByUsername(username);
        return messageRepository.countUnreadMessages(user);
    }

    @Transactional
    public Message recallMessage(String username, Long messageId) {
        User user = userService.getEntityByUsername(username);
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new RuntimeException("消息不存在"));
        if (!message.getSender().getId().equals(user.getId())) {
            throw new RuntimeException("只能撤回自己发送的消息");
        }
        // 2分钟撤回时限
        if (message.getCreatedAt() != null &&
                java.time.Duration.between(message.getCreatedAt(), LocalDateTime.now()).toMinutes() >= 2) {
            throw new RuntimeException("消息发送已超过2分钟，无法撤回");
        }
        message.setContent("[已撤回]");
        message.setMessageType(Message.MessageType.TEXT);
        message.setEncryptedKeyForReceiver(null);
        message.setEncryptedKeyForSender(null);
        return messageRepository.save(message);
    }

    @Transactional
    public Message deleteMessage(String username, Long messageId) {
        User user = userService.getEntityByUsername(username);
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new RuntimeException("消息不存在"));
        if (!message.getSender().getId().equals(user.getId()) && !message.getReceiver().getId().equals(user.getId())) {
            throw new RuntimeException("只能删除与自己相关的消息");
        }
        messageRepository.delete(message);
        return message; // 返回删除前的消息对象
    }

    public List<Message> getConversationByDate(String username, Long friendId, LocalDate date) {
        User user = userService.getEntityByUsername(username);
        User friend = userRepository.findById(friendId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = date.plusDays(1).atStartOfDay();
        return messageRepository.findConversationByDateRange(user, friend, start, end);
    }
}
