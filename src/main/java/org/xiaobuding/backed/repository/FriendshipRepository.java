package org.xiaobuding.backed.repository;

import org.xiaobuding.backed.entity.Friendship;
import org.xiaobuding.backed.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FriendshipRepository extends JpaRepository<Friendship, Long> {

    List<Friendship> findByUserAndStatus(User user, Friendship.FriendStatus status);

    List<Friendship> findByFriendAndStatus(User friend, Friendship.FriendStatus status);

    Optional<Friendship> findByUserAndFriend(User user, User friend);

    @Query("SELECT f FROM Friendship f WHERE (f.user = :user OR f.friend = :user) AND f.status = :status")
    List<Friendship> findAllFriendsByUser(@Param("user") User user, @Param("status") Friendship.FriendStatus status);

    boolean existsByUserAndFriend(User user, User friend);

    boolean existsByUserAndFriendAndStatus(User user, User friend, Friendship.FriendStatus status);
}
