package com.medibrief.doctor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.medibrief.agents.FormatterAgent;

class TemplateCatalogTest {

    private final TemplateCatalog catalog = new TemplateCatalog();

    @Test
    void loadsThePredefinedTemplatesInOrderWithTheirSections() {
        assertThat(catalog.all()).extracting(TemplateCatalog.SummaryTemplate::id).containsExactly("consultation");
        assertThat(catalog.defaultTemplate().sections()).containsExactly(
                "Symptoms", "Main problem", "Current medication", "Lab reports", "Health history");
        assertThat(catalog.find("quick")).isEmpty();
    }

    @Test
    void chiefComplaintIsFoundWhateverTheTemplate() {
        String sectioned = """
                ## 1. History and current symptoms
                - Main complaint: Fever for 3 days with chills [Patient]
                - Onset: 3 days ago [Patient]
                ## 2. Report summary
                - CBC, 2026-11-05 [Report: CBC, 2026-11-05]""";
        String detailed = """
                ### 1. Chief complaint
                * Cough for ten days [Patient]
                ### 2. History of present illness
                * Yellow phlegm [Patient]""";
        assertThat(FormatterAgent.chiefComplaintOf(sectioned)).isEqualTo("Fever for 3 days with chills");
        assertThat(FormatterAgent.chiefComplaintOf(detailed)).isEqualTo("Cough for ten days");
    }
}
