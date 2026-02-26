package org.xiaobuding.backed.service;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.xiaobuding.backed.dto.FriendRequestDTO;
import org.xiaobuding.backed.dto.UserDTO;
import org.xiaobuding.backed.entity.Friendship;
import org.xiaobuding.backed.entity.User;
import org.xiaobuding.backed.repository.FriendshipRepository;
import org.xiaobuding.backed.repository.MessageRepository;
import org.xiaobuding.backed.repository.UserRepository;
import org.xiaobuding.backed.websocket.ChatMessage;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class FriendService {

    private final FriendshipRepository friendshipRepository;
    private final UserRepository userRepository;
    private final MessageRepository messageRepository;
    private final UserService userService;
    private final SimpMessagingTemplate messagingTemplate;

    public FriendService(FriendshipRepository friendshipRepository,
                         UserRepository userRepository,
                         MessageRepository messageRepository,
                         UserService userService,
                         SimpMessagingTemplate messagingTemplate) {
        this.friendshipRepository = friendshipRepository;
        this.userRepository = userRepository;
        this.messageRepository = messageRepository;
        this.userService = userService;
        this.messagingTemplate = messagingTemplate;
    }

    public void sendFriendRequest(String senderUsername, Long targetUserId) {
        User sender = userService.getEntityByUsername(senderUsername);
        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new RuntimeException("目标用户不存在"));

        if (sender.getId().equals(target.getId())) {
            throw new RuntimeException("不能添加自己为好友");
        }

        // 检查是否已是好友（ACCEPTED）
        boolean alreadyFriends =
                friendshipRepository.existsByUserAndFriendAndStatus(sender, target, Friendship.FriendStatus.ACCEPTED)
                || friendshipRepository.existsByUserAndFriendAndStatus(target, sender, Friendship.FriendStatus.ACCEPTED);
        if (alreadyFriends) {
            throw new RuntimeException("你们已经是好友了");
        }

        // 检查是否已有待处理的请求（任意方向）
        boolean pendingExists =
                friendshipRepository.existsByUserAndFriendAndStatus(sender, target, Friendship.FriendStatus.PENDING)
                || friendshipRepository.existsByUserAndFriendAndStatus(target, sender, Friendship.FriendStatus.PENDING);
        if (pendingExists) {
            throw new RuntimeException("好友请求已发送，等待对方确认");
        }

        Friendship friendship = new Friendship();
        friendship.setUser(sender);
        friendship.setFriend(target);
        friendship.setStatus(Friendship.FriendStatus.PENDING);
        Friendship saved = friendshipRepository.save(friendship);

        // 通过 WebSocket 通知接收方有新的好友请求
        FriendRequestDTO notification = toDTO(saved);
        messagingTemplate.convertAndSendToUser(
                String.valueOf(target.getId()),
                "/queue/friend-requests",
                notification
        );
    }

    @Transactional
    public void acceptFriendRequest(String username, Long friendshipId) {
        Friendship friendship = friendshipRepository.findById(friendshipId)
                .orElseThrow(() -> new RuntimeException("好友请求不存在"));

        if (!friendship.getFriend().getUsername().equals(username)) {
            throw new RuntimeException("无权操作此请求");
        }

        friendship.setStatus(Friendship.FriendStatus.ACCEPTED);
        friendshipRepository.save(friendship);

        // 创建反向好友关系
        Friendship reverse = new Friendship();
        reverse.setUser(friendship.getFriend());
        reverse.setFriend(friendship.getUser());
        reverse.setStatus(Friendship.FriendStatus.ACCEPTED);
        friendshipRepository.save(reverse);

        // 通知请求发送方（添加方）好友已接受，实时更新好友列表
        FriendRequestDTO acceptedNotice = toDTO(friendship);
        messagingTemplate.convertAndSendToUser(
                String.valueOf(friendship.getUser().getId()),
                "/queue/friend-requests",
                acceptedNotice
        );
    }

    @Transactional
    public Long deleteFriend(String username, Long friendId) {
        User user = userService.getEntityByUsername(username);
        User friend = userRepository.findById(friendId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));

        // 双向删除：删除双方的好友关系记录，双方都不在对方的好友列表中
        friendshipRepository.findByUserAndFriend(user, friend)
                .ifPresent(friendshipRepository::delete);
        friendshipRepository.findByUserAndFriend(friend, user)
                .ifPresent(friendshipRepository::delete);

        // 返回删除方的userId，供Controller在事务提交后发送通知
        return user.getId();
    }

    /**
     * 发送好友删除通知（必须在事务提交后调用）
     */
    public void sendDeleteNotification(Long deleterId, Long deletedFriendId) {
        ChatMessage deleteNotice = new ChatMessage();
        deleteNotice.setSenderId(deleterId);
        deleteNotice.setReceiverId(deletedFriendId);
        deleteNotice.setMessageType("FRIEND_DELETED");
        messagingTemplate.convertAndSendToUser(
                String.valueOf(deletedFriendId),
                "/queue/messages",
                deleteNotice
        );
    }

    public boolean areFriends(Long userId, Long friendId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        User friend = userRepository.findById(friendId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        return friendshipRepository.existsByUserAndFriendAndStatus(user, friend, Friendship.FriendStatus.ACCEPTED);
    }

    /**
     * 用户资料（头像/昵称/签名等）更新后，向所有“和 TA 有关系的人”广播 PROFILE_UPDATED：
     * - 当前仍是好友的用户
     * - 以及所有曾经有过会话记录的用户（包括已经删除好友，但还在最近聊天里的对方）
     */
    public void broadcastProfileUpdated(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));

        Set<Long> targetIds = new HashSet<>();

        // 1）当前仍是好友的用户
        List<Friendship> relations =
                friendshipRepository.findAllFriendsByUser(user, Friendship.FriendStatus.ACCEPTED);
        for (Friendship relation : relations) {
            User friend = relation.getUser().equals(user) ? relation.getFriend() : relation.getUser();
            if (!friend.getId().equals(user.getId())) {
                targetIds.add(friend.getId());
            }
        }

        // 2）所有曾经和 TA 有过消息往来的用户（包括已删除好友）
        targetIds.addAll(messageRepository.findDistinctContactUserIds(user));

        // 广播 PROFILE_UPDATED 事件
        for (Long targetId : targetIds) {
            if (targetId == null || targetId.equals(user.getId())) continue;

            java.util.Map<String, Object> payload = new java.util.HashMap<>();
            payload.put("type", "PROFILE_UPDATED");
            payload.put("userId", user.getId());
            payload.put("username", user.getUsername());
            payload.put("avatarUrl", user.getAvatarUrl());
            payload.put("signature", user.getSignature());

            messagingTemplate.convertAndSendToUser(
                    String.valueOf(targetId),
                    "/queue/messages",
                    payload
            );
        }
    }

    public List<UserDTO> getFriendList(String username) {
        User user = userService.getEntityByUsername(username);
        List<Friendship> friendships = friendshipRepository.findByUserAndStatus(user, Friendship.FriendStatus.ACCEPTED);
        return friendships.stream()
                .map(f -> {
                    UserDTO dto = userService.toDTO(f.getFriend());
                    dto.setGroupName(f.getGroupName());
                    return dto;
                })
                .collect(Collectors.toList());
    }

    public List<FriendRequestDTO> getPendingRequests(String username) {
        User user = userService.getEntityByUsername(username);
        List<Friendship> pending = friendshipRepository.findByFriendAndStatus(user, Friendship.FriendStatus.PENDING);
        return pending.stream().map(this::toDTO).collect(Collectors.toList());
    }

    public void updateGroupName(String username, Long friendId, String groupName) {
        User user = userService.getEntityByUsername(username);
        User friend = userRepository.findById(friendId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        friendshipRepository.findByUserAndFriend(user, friend).ifPresent(f -> {
            f.setGroupName(groupName);
            friendshipRepository.save(f);
        });
    }

    private FriendRequestDTO toDTO(Friendship f) {
        return new FriendRequestDTO(
                f.getId(),
                userService.toDTO(f.getUser()),
                userService.toDTO(f.getFriend()),
                f.getStatus().name(),
                f.getGroupName(),
                f.getCreatedAt()
        );
    }
}
