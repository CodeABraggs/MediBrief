package com.medibrief.caselog;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Insert-and-read-only repository for the append-only case log.
 *
 * It extends the bare Spring Data {@link Repository} instead of JpaRepository,
 * so methods like delete() or deleteAll() simply do not exist here.
 */
public interface CaseEntryRepository extends Repository<CaseEntry, Long> {

    /** Only ever called with NEW entries (CaseEntry is @Immutable, so updates are ignored). */
    CaseEntry save(CaseEntry entry);

    List<CaseEntry> findByVisitIdOrderBySequenceNoAsc(Long visitId);

    List<CaseEntry> findByVisitIdAndTypeOrderBySequenceNoAsc(Long visitId, CaseEntryType type);

    Optional<CaseEntry> findFirstByVisitIdAndTypeOrderBySequenceNoDesc(Long visitId, CaseEntryType type);

    @Query("select coalesce(max(e.sequenceNo), 0) from CaseEntry e where e.visitId = :visitId")
    int findMaxSequenceNo(@Param("visitId") Long visitId);
}
