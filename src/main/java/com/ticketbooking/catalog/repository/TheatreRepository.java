package com.ticketbooking.catalog.repository;

import com.ticketbooking.catalog.entity.Theatre;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TheatreRepository extends JpaRepository<Theatre, Long> {

    List<Theatre> findByCityIdOrderByNameAsc(Long cityId);
}
