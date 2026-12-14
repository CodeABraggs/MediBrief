package com.medibrief.doctor;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class MedicationDirectory {
    private final JdbcClient jdbc;

    MedicationDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<String> suggest(String query) {
        String term = query.strip().replaceAll("[\\s-]+", "");
        if (term.length() < 2 || term.length() > 180) return List.of();

        return jdbc.sql("""
                SELECT name FROM (
                    SELECT name, LOCATE(LOWER(:term), REPLACE(REPLACE(LOWER(name), ' ', ''), '-', '')) AS match_position
                    FROM medication_catalog
                ) matches
                WHERE match_position > 0
                ORDER BY match_position, LOWER(name)
                LIMIT 8
                """).param("term", term).query(String.class).list();
    }
}
