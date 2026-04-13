package org.xiaobuding.backed.service;

import org.springframework.stereotype.Service;
import org.xiaobuding.backed.dto.UserDTO;
import org.xiaobuding.backed.entity.User;
import org.xiaobuding.backed.repository.UserRepository;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class UserService {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public UserDTO getUserById(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        return toDTO(user);
    }

    public UserDTO getUserByUsername(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        return toDTO(user);
    }

    public List<UserDTO> searchUsers(String keyword) {
        return userRepository.findByUsernameContainingIgnoreCase(keyword)
                .stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    public UserDTO updatePublicKey(String username, String publicKey) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        user.setPublicKey(publicKey);
        userRepository.save(user);
        return toDTO(user);
    }

    public UserDTO updateProfile(String username, Map<String, String> updates) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        if (updates.containsKey("username") && updates.get("username") != null && !updates.get("username").trim().isEmpty()) {
            String newUsername = updates.get("username").trim();
            if (!newUsername.equals(user.getUsername())) {
                user.setUsername(newUsername);
            }
        }
        if (updates.containsKey("email")) {
            String newEmail = updates.get("email");
            // 允许设置为null清空，但不允许空字符串（避免唯一约束冲突）
            if (newEmail == null || newEmail.trim().isEmpty()) {
                user.setEmail(null);
            } else if (!newEmail.equals(user.getEmail())) {
                user.setEmail(newEmail.trim());
            }
        }
        if (updates.containsKey("phone")) {
            String newPhone = updates.get("phone");
            // 允许设置为null清空，但不允许空字符串（避免唯一约束冲突）
            if (newPhone == null || newPhone.trim().isEmpty()) {
                user.setPhone(null);
            } else if (!newPhone.equals(user.getPhone())) {
                user.setPhone(newPhone.trim());
            }
        }
        if (updates.containsKey("avatarUrl")) {
            user.setAvatarUrl(updates.get("avatarUrl"));
        }
        if (updates.containsKey("signature")) {
            user.setSignature(updates.get("signature"));
        }
        
        userRepository.save(user);
        return toDTO(user);
    }

    public User getEntityByUsername(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
    }

    public UserDTO toDTO(User user) {
        return new UserDTO(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getPhone(),
                user.getAvatarUrl(),
                user.getSignature(),
                user.getPublicKey(),
                user.getIsOnline()
        );
    }
}
