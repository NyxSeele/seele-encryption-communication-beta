package org.xiaobuding.backed.controller;

import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.xiaobuding.backed.dto.ApiResponse;
import org.xiaobuding.backed.dto.MessageRequest;
import org.xiaobuding.backed.entity.Message;
import org.xiaobuding.backed.service.MessageService;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

    private final MessageService messageService;

    public MessageController(MessageService messageService) {
        this.messageService = messageService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Message>> sendMessage(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestBody MessageRequest request) {
        Message message = messageService.saveMessage(
                userDetails.getUsername(),
                request.getReceiverId(),
                request.getContent(),
                request.getMessageType(),
                request.getEncryptedKeyForReceiver(),
                request.getEncryptedKeyForSender(),
                request.getFileUrl(),
                request.getFileName()
        );
        return ResponseEntity.ok(ApiResponse.success(message));
    }

    @GetMapping("/conversation/{friendId}")
    public ResponseEntity<ApiResponse<List<Message>>> getConversation(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long friendId) {
        List<Message> messages = messageService.getConversation(userDetails.getUsername(), friendId);
        return ResponseEntity.ok(ApiResponse.success(messages));
    }

    @GetMapping("/conversation/{friendId}/paged")
    public ResponseEntity<ApiResponse<Page<Message>>> getConversationPaged(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long friendId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Page<Message> messages = messageService.getConversationPaged(userDetails.getUsername(), friendId, page, size);
        return ResponseEntity.ok(ApiResponse.success(messages));
    }

    @PutMapping("/read/{senderId}")
    public ResponseEntity<ApiResponse<Void>> markAsRead(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long senderId) {
        messageService.markAsRead(userDetails.getUsername(), senderId);
        return ResponseEntity.ok(ApiResponse.success("已标记为已读", null));
    }

    @GetMapping("/unread/count")
    public ResponseEntity<ApiResponse<Long>> countUnread(
            @AuthenticationPrincipal UserDetails userDetails) {
        long count = messageService.countUnread(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success(count));
    }

    @GetMapping("/conversation/{friendId}/history")
    public ResponseEntity<ApiResponse<List<Message>>> getHistory(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long friendId,
            @RequestParam String date) {
        LocalDate localDate = LocalDate.parse(date);
        List<Message> messages = messageService.getConversationByDate(userDetails.getUsername(), friendId, localDate);
        return ResponseEntity.ok(ApiResponse.success(messages));
    }

    @PutMapping("/{messageId}/recall")
    public ResponseEntity<ApiResponse<Void>> recallMessage(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long messageId) {
        messageService.recallMessage(userDetails.getUsername(), messageId);
        return ResponseEntity.ok(ApiResponse.success("已撤回", null));
    }

    @DeleteMapping("/{messageId}")
    public ResponseEntity<ApiResponse<Void>> deleteMessage(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long messageId) {
        messageService.deleteMessage(userDetails.getUsername(), messageId);
        return ResponseEntity.ok(ApiResponse.success("已删除", null));
    }
}
