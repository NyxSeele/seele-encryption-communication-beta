package org.xiaobuding.backed.websocket;

import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import org.xiaobuding.backed.entity.Message;
import org.xiaobuding.backed.repository.UserRepository;
import org.xiaobuding.backed.service.MessageService;

import org.xiaobuding.backed.service.FriendService;

import java.security.Principal;
import java.time.format.DateTimeFormatter;

@Controller
public class ChatController {

    private final SimpMessagingTemplate messagingTemplate;
    private final MessageService messageService;
    private final UserRepository userRepository;
    private final FriendService friendService;

    public ChatController(SimpMessagingTemplate messagingTemplate, MessageService messageService,
                          UserRepository userRepository, FriendService friendService) {
        this.messagingTemplate = messagingTemplate;
        this.messageService = messageService;
        this.userRepository = userRepository;
        this.friendService = friendService;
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
        Long senderId = Long.parseLong(principal.getName());

        // 双向校验好友关系：任意一方删除好友后都不能发消息
        boolean receiverHasSender = friendService.areFriends(chatMessage.getReceiverId(), senderId);
        boolean senderHasReceiver = friendService.areFriends(senderId, chatMessage.getReceiverId());
        if (!receiverHasSender || !senderHasReceiver) {
            // 好友关系不完整，发送失败通知给发送方
            ChatMessage errorNotice = new ChatMessage();
            errorNotice.setSenderId(senderId);
            errorNotice.setReceiverId(chatMessage.getReceiverId());
            errorNotice.setMessageType("SEND_FAILED");
            errorNotice.setContent("发送消息失败，请先添加对方为好友");
            messagingTemplate.convertAndSendToUser(
                    String.valueOf(senderId),
                    "/queue/messages",
                    errorNotice
            );
            return;
        }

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
