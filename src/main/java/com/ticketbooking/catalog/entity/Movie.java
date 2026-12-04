package com.ticketbooking.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

@Entity
@Table(name = "movies")
@Getter
@Setter
@NoArgsConstructor
public class Movie {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "language", nullable = false, length = 50)
    private String language;

    @Column(name = "genre", nullable = false, length = 100)
    private String genre;

    @Column(name = "duration_mins", nullable = false)
    private Integer durationMins;

    @Column(name = "release_date", nullable = false)
    private LocalDate releaseDate;

    public Movie(String title, String language, String genre, Integer durationMins, LocalDate releaseDate) {
        this.title = title;
        this.language = language;
        this.genre = genre;
        this.durationMins = durationMins;
        this.releaseDate = releaseDate;
    }
}
