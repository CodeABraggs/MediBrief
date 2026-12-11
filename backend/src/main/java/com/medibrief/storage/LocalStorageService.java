package com.medibrief.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import com.medibrief.common.ApiException;

/** Stores files in a folder on the local disk (app.storage.root). */
@Service
public class LocalStorageService implements StorageService {

    private final Path root;

    public LocalStorageService(@Value("${app.storage.root}") String rootDir) {
        this.root = Path.of(rootDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create storage folder " + root, e);
        }
    }

    @Override
    public String store(String folder, Long ownerId, byte[] content, String extension) {
        // We never use the uploaded filename on disk: a random name avoids clashes
        // and prevents tricks like "../../etc/passwd".
        String relativePath = folder + "/" + ownerId + "/" + UUID.randomUUID() + "." + extension;
        Path target = resolve(relativePath);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save file", e);
        }
        return relativePath;
    }

    @Override
    public Resource load(String storagePath) {
        Path file = resolve(storagePath);
        if (!Files.isRegularFile(file)) {
            throw ApiException.notFound("File not found");
        }
        return new FileSystemResource(file);
    }

    @Override
    public byte[] readBytes(String storagePath) {
        try {
            return Files.readAllBytes(resolve(storagePath));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read file " + storagePath, e);
        }
    }

    /** Turns a stored relative path into a real path, refusing anything outside the root. */
    private Path resolve(String relativePath) {
        Path path = root.resolve(relativePath).normalize();
        if (!path.startsWith(root)) {
            throw ApiException.badRequest("Invalid file path");
        }
        return path;
    }
}
