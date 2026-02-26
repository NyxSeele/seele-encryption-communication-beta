package org.xiaobuding.backed.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.xiaobuding.backed.dto.ApiResponse;
import org.xiaobuding.backed.dto.UserDTO;
import org.xiaobuding.backed.service.FriendService;
import org.xiaobuding.backed.service.UserService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;
    private final FriendService friendService;

    public UserController(UserService userService, FriendService friendService) {
        this.userService = userService;
        this.friendService = friendService;
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserDTO>> getCurrentUser(@AuthenticationPrincipal UserDetails userDetails) {
        UserDTO user = userService.getUserByUsername(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success(user));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<UserDTO>> getUserById(@PathVariable Long id) {
        UserDTO user = userService.getUserById(id);
        return ResponseEntity.ok(ApiResponse.success(user));
    }

    @GetMapping("/search")
    public ResponseEntity<ApiResponse<List<UserDTO>>> searchUsers(@RequestParam String keyword) {
        List<UserDTO> users = userService.searchUsers(keyword);
        return ResponseEntity.ok(ApiResponse.success(users));
    }

    @PutMapping("/public-key")
    public ResponseEntity<ApiResponse<UserDTO>> updatePublicKey(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestBody Map<String, String> body) {
        String publicKey = body.get("publicKey");
        UserDTO user = userService.updatePublicKey(userDetails.getUsername(), publicKey);
        return ResponseEntity.ok(ApiResponse.success("公钥更新成功", user));
    }

    @PutMapping("/profile")
    public ResponseEntity<ApiResponse<UserDTO>> updateProfile(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestBody Map<String, String> body) {
        UserDTO user = userService.updateProfile(userDetails.getUsername(), body);
        // 资料更新成功后，广播给所有好友，让对方实时刷新头像/昵称等
        friendService.broadcastProfileUpdated(user.getId());
        return ResponseEntity.ok(ApiResponse.success("资料更新成功", user));
    }
}
