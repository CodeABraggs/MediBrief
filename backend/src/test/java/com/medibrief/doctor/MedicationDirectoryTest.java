package com.medibrief.doctor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class MedicationDirectoryTest {
    @Test
    void ranksNamePrefixesAheadOfSubstringMatchesAndLimitsResults() {
        var db = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2)
                .addScript("db/migration/V13__medication_catalog.sql").build();
        try {
            var directory = new MedicationDirectory(JdbcClient.create(db));
            assertThat(directory.suggest(" PARA ")).startsWith("Para-aminosalicylic acid", "Paracetamol")
                    .contains("Proparacaine");
            assertThat(directory.suggest("in")).hasSize(8);
            assertThat(directory.suggest("Dolo650")).containsExactly("Dolo 650");
            assertThat(directory.suggest("%_")).isEmpty();
        } finally {
            db.shutdown();
        }
    }
}
