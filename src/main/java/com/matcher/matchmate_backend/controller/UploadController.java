package com.matcher.matchmate_backend.controller;

import com.matcher.matchmate_backend.security.AuthenticatedUserPrincipal;
import com.matcher.matchmate_backend.service.ChatMediaQuotaService;
import com.matcher.matchmate_backend.storage.ImageProcessingService;
import com.matcher.matchmate_backend.storage.Mp4Probe;
import com.matcher.matchmate_backend.storage.StorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Uploads a profile photo or a listing's photos through the backend (not a presigned direct-
 * to-bucket upload), so {@link ImageProcessingService} can enforce the size budgets server-side
 * regardless of what the client already did. See the implementation plan for the trade-off.
 */
@RestController
@RequestMapping("/api/v1/uploads")
public class UploadController {

    private static final int PROFILE_PHOTO_MAX_DIMENSION = 1024;
    private static final int LISTING_PHOTO_MAX_DIMENSION = 1600;
    private static final int THUMBNAIL_MAX_DIMENSION = 480;
    private static final long THUMBNAIL_MAX_BYTES = 45 * 1024;
    private static final int MAX_LISTING_PHOTOS = 10;

    private final StorageService storageService;
    private final ImageProcessingService imageProcessingService;

    @Value("${app.storage.max-profile-photo-bytes}")
    private long maxProfilePhotoBytes;

    @Value("${app.storage.max-listing-photos-total-bytes}")
    private long maxListingPhotosTotalBytes;

    @Value("${app.storage.max-chat-gif-bytes:5242880}")
    private long maxChatGifBytes;

    @Value("${app.storage.max-chat-audio-bytes:8388608}")
    private long maxChatAudioBytes;

    /** Room walkthrough clip, after the app trimmed and compressed it; stays under the proxy's 16 MB. */
    @Value("${app.storage.max-listing-video-bytes:15728640}")
    private long maxListingVideoBytes;

    /** The app caps clips at 30 seconds; a second of slack covers container rounding. */
    private static final double MAX_LISTING_VIDEO_SECONDS = 31.0;

    private final ChatMediaQuotaService mediaQuotaService;

    public UploadController(
            StorageService storageService,
            ImageProcessingService imageProcessingService,
            ChatMediaQuotaService mediaQuotaService
    ) {
        this.storageService = storageService;
        this.imageProcessingService = imageProcessingService;
        this.mediaQuotaService = mediaQuotaService;
    }

    @PostMapping("/profile-photo")
    public ResponseEntity<Map<String, String>> uploadProfilePhoto(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam("file") MultipartFile file
    ) {
        byte[] rawBytes = readBytes(file);
        byte[] compressed = imageProcessingService.recompress(
                rawBytes, PROFILE_PHOTO_MAX_DIMENSION, maxProfilePhotoBytes);

        String baseKey = "profile/" + principal.getUserId() + "/" + UUID.randomUUID();
        StorageService.StoredObject stored = storageService.upload(baseKey + ".jpg", compressed, "image/jpeg");
        uploadThumbnailSafely(baseKey + "_thumb.jpg", compressed);

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("url", stored.url()));
    }

    @PostMapping("/listing-photos")
    public ResponseEntity<Map<String, List<String>>> uploadListingPhotos(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam("files") List<MultipartFile> files
    ) {
        if (files.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No files provided");
        }
        if (files.size() > MAX_LISTING_PHOTOS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At most " + MAX_LISTING_PHOTOS + " photos per listing");
        }

        List<byte[]> raw = files.stream().map(UploadController::readBytes).toList();
        List<byte[]> compressed = imageProcessingService.recompressBatch(
                raw, LISTING_PHOTO_MAX_DIMENSION, maxListingPhotosTotalBytes);

        List<String> urls = compressed.stream()
                .map(bytes -> {
                    String baseKey = "listings/" + principal.getUserId() + "/" + UUID.randomUUID();
                    String url = storageService.upload(baseKey + ".jpg", bytes, "image/jpeg").url();
                    uploadThumbnailSafely(baseKey + "_thumb.jpg", bytes);
                    return url;
                })
                .toList();

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("urls", urls));
    }

    private void uploadThumbnailSafely(String thumbKey, byte[] sourceJpeg) {
        try {
            byte[] thumb = imageProcessingService.recompress(
                    sourceJpeg, THUMBNAIL_MAX_DIMENSION, THUMBNAIL_MAX_BYTES);
            storageService.upload(thumbKey, thumb, "image/jpeg");
        } catch (Exception ignored) {
            // Best-effort companion thumbnail; never block the primary upload.
        }
    }

    /** One short walkthrough video for a room: MP4, at most 30 seconds, stored as-is. */
    @PostMapping("/listing-video")
    public ResponseEntity<Map<String, String>> uploadListingVideo(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam("file") MultipartFile file
    ) {
        byte[] bytes = readBytes(file);
        if (bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file provided");
        }
        if (bytes.length > maxListingVideoBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Videos can be at most " + (maxListingVideoBytes / (1024 * 1024)) + " MB");
        }
        if (!Mp4Probe.isMp4(bytes)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only MP4 videos are accepted here");
        }
        double seconds = Mp4Probe.durationSeconds(bytes).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the video's length"));
        if (seconds > MAX_LISTING_VIDEO_SECONDS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Videos can be at most 30 seconds");
        }
        String key = "listings/" + principal.getUserId() + "/" + UUID.randomUUID() + ".mp4";
        StorageService.StoredObject stored = storageService.upload(key, bytes, "video/mp4");
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("url", stored.url()));
    }

    /** One short clip for a community post or a story: MP4, at most 30 seconds, stored as-is. */
    @PostMapping("/community-video")
    public ResponseEntity<Map<String, String>> uploadCommunityVideo(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam("file") MultipartFile file
    ) {
        byte[] bytes = readBytes(file);
        if (bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file provided");
        }
        if (bytes.length > maxListingVideoBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Videos can be at most " + (maxListingVideoBytes / (1024 * 1024)) + " MB");
        }
        if (!Mp4Probe.isMp4(bytes)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only MP4 videos are accepted here");
        }
        double seconds = Mp4Probe.durationSeconds(bytes).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the video's length"));
        if (seconds > MAX_LISTING_VIDEO_SECONDS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Videos can be at most 30 seconds");
        }
        String key = "community/" + principal.getUserId() + "/" + UUID.randomUUID() + ".mp4";
        StorageService.StoredObject stored = storageService.upload(key, bytes, "video/mp4");
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("url", stored.url()));
    }

    /**
     * Chat photos: up to {@link ChatMediaQuotaService#DAILY_PHOTO_LIMIT} per message, the same
     * dimension / total-size budget as listing photos, and checked against today's allowance
     * before any bytes are stored. The quota is <em>consumed</em> only when the message is sent.
     */
    @PostMapping("/chat-images")
    public ResponseEntity<Map<String, List<String>>> uploadChatImages(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam("files") List<MultipartFile> files
    ) {
        if (files.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No files provided");
        }
        if (files.size() > ChatMediaQuotaService.DAILY_PHOTO_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "At most " + ChatMediaQuotaService.DAILY_PHOTO_LIMIT + " photos at a time");
        }
        mediaQuotaService.requireAllowance(principal.getUserId(), files.size());

        List<byte[]> raw = files.stream().map(UploadController::readBytes).toList();
        List<byte[]> compressed = imageProcessingService.recompressBatch(
                raw, LISTING_PHOTO_MAX_DIMENSION, maxListingPhotosTotalBytes);

        List<String> urls = compressed.stream()
                .map(bytes -> {
                    String key = "chat/" + principal.getUserId() + "/" + UUID.randomUUID() + ".jpg";
                    return storageService.upload(key, bytes, "image/jpeg").url();
                })
                .toList();

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("urls", urls));
    }

    /** A GIF from the user's gallery, stored as-is (re-encoding would drop the animation). */
    @PostMapping("/chat-gif")
    public ResponseEntity<Map<String, String>> uploadChatGif(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam("file") MultipartFile file
    ) {
        byte[] bytes = readBytes(file);
        if (bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file provided");
        }
        if (bytes.length > maxChatGifBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "GIFs can be at most " + (maxChatGifBytes / (1024 * 1024)) + " MB");
        }
        if (!isGif(bytes)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only GIF files are accepted here");
        }
        String key = "chat/" + principal.getUserId() + "/" + UUID.randomUUID() + ".gif";
        StorageService.StoredObject stored = storageService.upload(key, bytes, "image/gif");
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("url", stored.url()));
    }

    /**
     * A voice message clip: AAC in an MP4/M4A container, as the app records it, stored as-is.
     * Five minutes at the app's bitrate is well under the cap.
     */
    @PostMapping("/chat-audio")
    public ResponseEntity<Map<String, String>> uploadChatAudio(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal,
            @RequestParam("file") MultipartFile file
    ) {
        byte[] bytes = readBytes(file);
        if (bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No file provided");
        }
        if (bytes.length > maxChatAudioBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Voice messages can be at most " + (maxChatAudioBytes / (1024 * 1024)) + " MB");
        }
        if (!isMp4(bytes)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only M4A voice clips are accepted here");
        }
        String key = "chat/" + principal.getUserId() + "/" + UUID.randomUUID() + ".m4a";
        StorageService.StoredObject stored = storageService.upload(key, bytes, "audio/mp4");
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("url", stored.url()));
    }

    /** Magic-number check for an MP4 family file (M4A): an "ftyp" box at offset 4. */
    public static boolean isMp4(byte[] bytes) {
        return bytes.length >= 12
                && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p';
    }

    /** Magic-number check: "GIF87a" / "GIF89a". */
    private static boolean isGif(byte[] bytes) {
        return bytes.length >= 6
                && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F'
                && bytes[3] == '8' && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a';
    }

    private static byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read uploaded file", e);
        }
    }
}
