package com.sporligi.yonetimsistemi.service;

import com.sporligi.yonetimsistemi.repository.UserRepository;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Spring Security girişini users tablosuna bağlar. Rol "ADMIN" → yetki "ROLE_ADMIN"; pasif kullanıcı disabled. */
@Service
public class KullaniciDetayServisi implements UserDetailsService {

    private final UserRepository userRepository;

    public KullaniciDetayServisi(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String kullaniciAdi) {
        return userRepository.adIleBul(kullaniciAdi == null ? "" : kullaniciAdi.trim())
                .map(u -> User.withUsername(u.getUsername())
                        .password(u.getPassword())
                        .roles(u.getRole())
                        .disabled(!u.isActive())
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Kullanıcı bulunamadı"));
    }
}
