package com.sporligi.yonetimsistemi.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class StandingDTO {
    private Long teamId;
    private String teamName;
    private String facultyOrCity;
    private Long played;
    private Long won;
    private Long drawn;
    private Long lost;
    private Long goalsFor;
    private Long goalsAgainst;
    private Long goalDifference;
    private Long points;
}