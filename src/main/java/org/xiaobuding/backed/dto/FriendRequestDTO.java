package org.xiaobuding.backed.dto;

import java.time.LocalDateTime;

public class FriendRequestDTO {

    private Long id;
    private UserDTO user;
    private UserDTO friend;
    private String status;
    private String groupName;
    private LocalDateTime createdAt;

    public FriendRequestDTO() {}

    public FriendRequestDTO(Long id, UserDTO user, UserDTO friend, String status, String groupName, LocalDateTime createdAt) {
        this.id = id;
        this.user = user;
        this.friend = friend;
        this.status = status;
        this.groupName = groupName;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public UserDTO getUser() { return user; }
    public void setUser(UserDTO user) { this.user = user; }

    public UserDTO getFriend() { return friend; }
    public void setFriend(UserDTO friend) { this.friend = friend; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
