package org.xiaobuding.backed.websocket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.xiaobuding.backed.entity.Friendship;
import org.xiaobuding.backed.entity.User;
import org.xiaobuding.backed.repository.FriendshipRepository;
import org.xiaobuding.backed.repository.UserRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class WebSocketEventListener {

    private static final Logger log = LoggerFactory.getLogger(WebSocketEventListener.class);

    private final UserRepository userRepository;
    private final FriendshipRepository friendshipRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public WebSocketEventListener(UserRepository userRepository,
                                   FriendshipRepository friendshipRepository,
                                   SimpMessagingTemplate messagingTemplate) {
        this.userRepository = userRepository;
        this.friendshipRepository = friendshipRepository;
        this.messagingTemplate = messagingTemplate;
    }

    @EventListener
    public void handleConnect(SessionConnectedEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        if (accessor.getUser() == null) return;

        String userIdStr = accessor.getUser().getName();
        updateOnlineStatus(userIdStr, true);
    }

    @EventListener
    public void handleDisconnect(SessionDisconnectEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        if (accessor.getUser() == null) return;

        String userIdStr = accessor.getUser().getName();
        updateOnlineStatus(userIdStr, false);
    }

    private void updateOnlineStatus(String userIdStr, boolean isOnline) {
        try {
            Long userId = Long.parseLong(userIdStr);
            User user = userRepository.findById(userId).orElse(null);
            if (user == null) return;

            user.setIsOnline(isOnline);
            userRepository.save(user);

            // 通知所有互为好友的用户（含“反向好友关系”记录），避免只通知 user->friend 单向导致重加好友后状态不同步
            List<Friendship> friendships = friendshipRepository.findAllFriendsByUser(
                    user, Friendship.FriendStatus.ACCEPTED);

            Map<String, Object> statusMsg = new HashMap<>();
            statusMsg.put("type", "ONLINE_STATUS");
            statusMsg.put("userId", userId);
            statusMsg.put("isOnline", isOnline);

            for (Friendship fs : friendships) {
                User other = fs.getUser().getId().equals(userId) ? fs.getFriend() : fs.getUser();
                if (other.getId().equals(userId)) {
                    continue;
                }
                messagingTemplate.convertAndSendToUser(
                        String.valueOf(other.getId()),
                        "/queue/messages",
                        statusMsg
                );
            }

            log.debug("用户 {} ({}) {}", user.getUsername(), userId, isOnline ? "上线" : "下线");
        } catch (NumberFormatException e) {
            log.warn("无效的用户ID: {}", userIdStr);
        }
    }
}
