package org.xiaobuding.backed.dto;

public class AuthResponse {

    private String token;
    private Long userId;
    private String username;
    private String email;
    private String phone;
    private String avatarUrl;
    private String publicKey;

    // Constructors
    public AuthResponse() {}

    public AuthResponse(String token, Long userId, String username, String email, String phone, String avatarUrl, String publicKey) {
        this.token = token;
        this.userId = userId;
        this.username = username;
        this.email = email;
        this.phone = phone;
        this.avatarUrl = avatarUrl;
        this.publicKey = publicKey;
    }

    // Getters and Setters
    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }

    public String getPublicKey() { return publicKey; }
    public void setPublicKey(String publicKey) { this.publicKey = publicKey; }
}
