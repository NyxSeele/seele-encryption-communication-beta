package org.xiaobuding.backed.repository;

import org.xiaobuding.backed.entity.Message;
import org.xiaobuding.backed.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Repository
public interface MessageRepository extends JpaRepository<Message, Long> {

    @Query("SELECT m FROM Message m WHERE (m.sender = :user1 AND m.receiver = :user2) OR (m.sender = :user2 AND m.receiver = :user1) ORDER BY m.createdAt DESC")
    Page<Message> findConversation(@Param("user1") User user1, @Param("user2") User user2, Pageable pageable);

    @Query("SELECT m FROM Message m WHERE (m.sender = :user1 AND m.receiver = :user2) OR (m.sender = :user2 AND m.receiver = :user1) ORDER BY m.createdAt ASC")
    List<Message> findConversationAsc(@Param("user1") User user1, @Param("user2") User user2);

    @Modifying
    @Query("UPDATE Message m SET m.isRead = true WHERE m.sender = :sender AND m.receiver = :receiver AND m.isRead = false")
    void markAsRead(@Param("sender") User sender, @Param("receiver") User receiver);

    @Query("SELECT COUNT(m) FROM Message m WHERE m.receiver = :receiver AND m.isRead = false")
    long countUnreadMessages(@Param("receiver") User receiver);

    @Query("SELECT COUNT(m) FROM Message m WHERE m.sender = :sender AND m.receiver = :receiver AND m.isRead = false")
    long countUnreadFromSender(@Param("sender") User sender, @Param("receiver") User receiver);

    @Query("SELECT m FROM Message m WHERE ((m.sender = :user1 AND m.receiver = :user2) OR (m.sender = :user2 AND m.receiver = :user1)) AND m.createdAt >= :start AND m.createdAt < :end ORDER BY m.createdAt ASC")
    List<Message> findConversationByDateRange(@Param("user1") User user1, @Param("user2") User user2,
                                              @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    /**
     * 查出与指定用户有过任何收发消息记录的所有对端用户 id（包括已删除好友的历史会话）。
     */
    @Query("SELECT DISTINCT CASE WHEN m.sender = :user THEN m.receiver.id ELSE m.sender.id END " +
           "FROM Message m WHERE m.sender = :user OR m.receiver = :user")
    Set<Long> findDistinctContactUserIds(@Param("user") User user);
}
