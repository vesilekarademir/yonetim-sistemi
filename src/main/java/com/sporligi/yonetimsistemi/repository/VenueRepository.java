package com.sporligi.yonetimsistemi.repository;

import com.sporligi.yonetimsistemi.entity.Venue;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VenueRepository extends JpaRepository<Venue, Long> {
}