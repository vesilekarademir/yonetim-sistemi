package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Giriş: kullanıcı adı büyük-küçük harf farkı gözetilmeden eşlenir (ux_users_username_lower ile aynı kural). */
    @Query("SELECT u FROM User u WHERE lower(u.username) = lower(:username)")
    Optional<User> adIleBul(String username);

    @Query("SELECT count(u) > 0 FROM User u WHERE lower(u.username) = lower(:username)")
    boolean adKullaniliyor(String username);

    @Query("SELECT u FROM User u ORDER BY u.active DESC, u.role, lower(u.username)")
    List<User> liste();
}
