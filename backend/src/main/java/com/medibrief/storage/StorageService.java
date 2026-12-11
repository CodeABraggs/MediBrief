package com.medibrief.storage;

import org.springframework.core.io.Resource;

/**
 * Where uploaded files (report images/PDFs, voice recordings) are kept.
 * The app only talks to this interface, so the local-disk version can later be
 * swapped for S3 without touching the rest of the code.
 */
public interface StorageService {

    /**
     * Saves the bytes and returns a storage path (e.g. "reports/12/3f2a....png")
     * to keep in the database.
     */
    String store(String folder, Long ownerId, byte[] content, String extension);

    Resource load(String storagePath);

    byte[] readBytes(String storagePath);
}
