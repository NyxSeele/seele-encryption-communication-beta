package org.xiaobuding.backed.dto;

public class UserDTO {

    private Long id;
    private String username;
    private String email;
    private String phone;
    private String avatarUrl;
    private String signature;
    private String publicKey;
    private Boolean isOnline;
    private String groupName;

    // Constructors
    public UserDTO() {}

    public UserDTO(Long id, String username, String email, String phone, String avatarUrl, String signature, String publicKey, Boolean isOnline) {
        this.id = id;
        this.username = username;
        this.email = email;
        this.phone = phone;
        this.avatarUrl = avatarUrl;
        this.signature = signature;
        this.publicKey = publicKey;
        this.isOnline = isOnline;
    }

    public UserDTO(Long id, String username, String email, String phone, String avatarUrl, String signature, String publicKey, Boolean isOnline, String groupName) {
        this(id, username, email, phone, avatarUrl, signature, publicKey, isOnline);
        this.groupName = groupName;
    }

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }

    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }

    public String getPublicKey() { return publicKey; }
    public void setPublicKey(String publicKey) { this.publicKey = publicKey; }

    public Boolean getIsOnline() { return isOnline; }
    public void setIsOnline(Boolean isOnline) { this.isOnline = isOnline; }

    public String getGroupName() { return groupName; }
    public void setGroupName(String groupName) { this.groupName = groupName; }
}
