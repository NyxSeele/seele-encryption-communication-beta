package org.xiaobuding.backed.service;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.xiaobuding.backed.dto.FriendRequestDTO;
import org.xiaobuding.backed.dto.UserDTO;
import org.xiaobuding.backed.entity.Friendship;
import org.xiaobuding.backed.entity.User;
import org.xiaobuding.backed.repository.FriendshipRepository;
import org.xiaobuding.backed.repository.UserRepository;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class FriendService {

    private final FriendshipRepository friendshipRepository;
    private final UserRepository userRepository;
    private final UserService userService;
    private final SimpMessagingTemplate messagingTemplate;

    public FriendService(FriendshipRepository friendshipRepository, UserRepository userRepository,
                         UserService userService, SimpMessagingTemplate messagingTemplate) {
        this.friendshipRepository = friendshipRepository;
        this.userRepository = userRepository;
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
    }

    @Transactional
    public void deleteFriend(String username, Long friendId) {
        User user = userService.getEntityByUsername(username);
        User friend = userRepository.findById(friendId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));

        friendshipRepository.findByUserAndFriend(user, friend)
                .ifPresent(friendshipRepository::delete);
        friendshipRepository.findByUserAndFriend(friend, user)
                .ifPresent(friendshipRepository::delete);
    }

    public List<UserDTO> getFriendList(String username) {
        User user = userService.getEntityByUsername(username);
        List<Friendship> friendships = friendshipRepository.findByUserAndStatus(user, Friendship.FriendStatus.ACCEPTED);
        return friendships.stream()
                .map(f -> userService.toDTO(f.getFriend()))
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
