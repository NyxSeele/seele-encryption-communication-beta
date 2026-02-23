package org.xiaobuding.backed.websocket;

import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.xiaobuding.backed.entity.Message;
import org.xiaobuding.backed.repository.UserRepository;
import org.xiaobuding.backed.service.MessageService;

import java.security.Principal;
import java.time.format.DateTimeFormatter;

@Controller
public class ChatController {

    private final SimpMessagingTemplate messagingTemplate;
    private final MessageService messageService;
    private final UserRepository userRepository;

    public ChatController(SimpMessagingTemplate messagingTemplate, MessageService messageService,
                          UserRepository userRepository) {
        this.messagingTemplate = messagingTemplate;
        this.messageService = messageService;
        this.userRepository = userRepository;
    }

    // principal.getName() 现在返回 userId 字符串，通过 UserRepository 转换为用户名
    private String getUsernameFromPrincipal(Principal principal) {
        Long userId = Long.parseLong(principal.getName());
        return userRepository.findById(userId)
                .map(u -> u.getUsername())
                .orElseThrow(() -> new RuntimeException("用户不存在: " + userId));
    }

    @MessageMapping("/chat.send")
    public void sendMessage(@Payload ChatMessage chatMessage, Principal principal) {
        Message saved = messageService.saveMessage(
                getUsernameFromPrincipal(principal),
                chatMessage.getReceiverId(),
                chatMessage.getContent(),
                chatMessage.getMessageType(),
                chatMessage.getEncryptedKeyForReceiver(),
                chatMessage.getEncryptedKeyForSender(),
                chatMessage.getFileUrl(),
                chatMessage.getFileName()
        );

        chatMessage.setSenderId(saved.getSender().getId());
        chatMessage.setSenderUsername(saved.getSender().getUsername());
        chatMessage.setMessageId(saved.getId());
        chatMessage.setCreatedAt(saved.getCreatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));

        // 推送给接收方（用 userId 字符串，与前端订阅 /user/{userId}/queue/messages 一致）
        messagingTemplate.convertAndSendToUser(
                String.valueOf(chatMessage.getReceiverId()),
                "/queue/messages",
                chatMessage
        );

        // 回显给发送方（用 senderId，而非 principal.getName() 用户名）
        messagingTemplate.convertAndSendToUser(
                String.valueOf(saved.getSender().getId()),
                "/queue/messages",
                chatMessage
        );
    }

    @MessageMapping("/chat.read")
    public void markRead(@Payload ChatMessage chatMessage, Principal principal) {
        messageService.markAsRead(getUsernameFromPrincipal(principal), chatMessage.getSenderId());

        ChatMessage readNotice = new ChatMessage();
        readNotice.setSenderId(chatMessage.getSenderId());
        readNotice.setReceiverId(chatMessage.getReceiverId());
        readNotice.setMessageType("READ");

        messagingTemplate.convertAndSendToUser(
                String.valueOf(chatMessage.getSenderId()),
                "/queue/messages",
                readNotice
        );
    }
}
