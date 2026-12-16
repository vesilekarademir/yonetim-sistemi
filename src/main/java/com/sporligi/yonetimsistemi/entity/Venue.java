package com.sporligi.yonetimsistemi.entity;

import jakarta.persistence.*;
import lombok.*;

import java.util.HashSet;
import java.util.Set;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "venues")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Venue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "campus_location", length = 100)
    private String campusLocation;

    private Integer capacity;

    /** Sahanın uygun olduğu spor türleri (venue_sports, V7). Değişince Hibernate satırları siler ve yeniden ekler. */
    @ElementCollection
    @CollectionTable(name = "venue_sports", joinColumns = @JoinColumn(name = "venue_id"))
    @Column(name = "sport_type", length = 20, nullable = false)
    @Builder.Default
    private Set<String> sporlar = new HashSet<>();
}
