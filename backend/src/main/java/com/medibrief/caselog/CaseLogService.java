package com.medibrief.caselog;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only way the rest of the app writes to the case log: append() adds a new
 * entry with the next sequence number. There is deliberately no update or delete.
 */
@Service
public class CaseLogService {

    private final CaseEntryRepository repository;

    public CaseLogService(CaseEntryRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public CaseEntry append(Long visitId, CaseEntryType type, String content) {
        // Visits are processed one request at a time, so max+1 is safe here.
        // The unique (visit_id, sequence_no) constraint catches any mistake.
        int nextSequenceNo = repository.findMaxSequenceNo(visitId) + 1;
        return repository.save(new CaseEntry(visitId, nextSequenceNo, type, content));
    }

    @Transactional(readOnly = true)
    public List<CaseEntry> getEntries(Long visitId) {
        return repository.findByVisitIdOrderBySequenceNoAsc(visitId);
    }

    @Transactional(readOnly = true)
    public List<CaseEntry> getEntries(Long visitId, CaseEntryType type) {
        return repository.findByVisitIdAndTypeOrderBySequenceNoAsc(visitId, type);
    }

    @Transactional(readOnly = true)
    public Optional<CaseEntry> getLatest(Long visitId, CaseEntryType type) {
        return repository.findFirstByVisitIdAndTypeOrderBySequenceNoDesc(visitId, type);
    }
}
