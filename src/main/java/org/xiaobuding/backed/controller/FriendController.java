package org.xiaobuding.backed.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.xiaobuding.backed.dto.ApiResponse;
import org.xiaobuding.backed.dto.FriendRequestDTO;
import org.xiaobuding.backed.dto.UserDTO;
import org.xiaobuding.backed.service.FriendService;


import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/friends")
public class FriendController {

    private final FriendService friendService;

    public FriendController(FriendService friendService) {
        this.friendService = friendService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<UserDTO>>> getFriendList(
            @AuthenticationPrincipal UserDetails userDetails) {
        List<UserDTO> friends = friendService.getFriendList(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success(friends));
    }

    @PostMapping("/request/{targetUserId}")
    public ResponseEntity<ApiResponse<Void>> sendFriendRequest(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long targetUserId) {
        friendService.sendFriendRequest(userDetails.getUsername(), targetUserId);
        return ResponseEntity.ok(ApiResponse.success("好友请求已发送", null));
    }

    @PutMapping("/accept/{friendshipId}")
    public ResponseEntity<ApiResponse<Void>> acceptFriendRequest(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long friendshipId) {
        friendService.acceptFriendRequest(userDetails.getUsername(), friendshipId);
        return ResponseEntity.ok(ApiResponse.success("已接受好友请求", null));
    }

    @DeleteMapping("/{friendId}")
    public ResponseEntity<ApiResponse<Void>> deleteFriend(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long friendId) {
        // deleteFriend是@Transactional方法，返回后事务已提交
        Long deleterId = friendService.deleteFriend(userDetails.getUsername(), friendId);
        // 事务提交后再发送WebSocket通知，确保被删除方loadFriends能查到最新数据
        friendService.sendDeleteNotification(deleterId, friendId);
        return ResponseEntity.ok(ApiResponse.success("已删除好友", null));
    }

    @GetMapping("/pending")
    public ResponseEntity<ApiResponse<List<FriendRequestDTO>>> getPendingRequests(
            @AuthenticationPrincipal UserDetails userDetails) {
        List<FriendRequestDTO> requests = friendService.getPendingRequests(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success(requests));
    }

    @PutMapping("/{friendId}/group")
    public ResponseEntity<ApiResponse<Void>> updateGroupName(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long friendId,
            @RequestBody Map<String, String> body) {
        friendService.updateGroupName(userDetails.getUsername(), friendId, body.get("groupName"));
        return ResponseEntity.ok(ApiResponse.success("分组已更新", null));
    }
}
