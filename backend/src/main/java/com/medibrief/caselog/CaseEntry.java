package com.medibrief.caselog;

import java.time.Instant;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One entry in a visit's append-only case log.
 *
 * Why append-only: if an AI rewrites the summary after every answer, facts can
 * drift or silently disappear. Instead we only ever ADD entries, and the
 * current state of a case is simply all entries read in order.
 *
 * @Immutable tells Hibernate never to issue UPDATE statements for this entity,
 * and there are no setters, so an entry cannot change after it is written.
 */
@Entity
@Immutable
@Table(name = "case_entries")
public class CaseEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "visit_id", nullable = false)
    private Long visitId;

    @Column(name = "sequence_no", nullable = false)
    private int sequenceNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CaseEntryType type;

    @Column(nullable = false)
    private String content;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CaseEntry() {
    }

    public CaseEntry(Long visitId, int sequenceNo, CaseEntryType type, String content) {
        this.visitId = visitId;
        this.sequenceNo = sequenceNo;
        this.type = type;
        this.content = content;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getVisitId() {
        return visitId;
    }

    public int getSequenceNo() {
        return sequenceNo;
    }

    public CaseEntryType getType() {
        return type;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
