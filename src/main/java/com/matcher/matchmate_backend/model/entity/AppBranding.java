package com.matcher.matchmate_backend.model.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.OffsetDateTime;

@Entity
@Table(name = "app_branding")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AppBranding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "app_name", nullable = false, length = 100)
    @Builder.Default
    private String appName = "MateEazy";

    @Column(name = "tagline", length = 255)
    @Builder.Default
    private String tagline = "Find your ideal flatmate & room";

    @Column(name = "primary_color", nullable = false, length = 10)
    @Builder.Default
    private String primaryColor = "#6750A4";

    @Column(name = "logo_url", length = 500)
    private String logoUrl;

    @Column(name = "splash_image_url", length = 500)
    private String splashImageUrl;

    @Column(name = "support_email", length = 100)
    @Builder.Default
    private String supportEmail = "support@mateeazy.com";

    @Column(name = "terms_url", length = 500)
    private String termsUrl;

    @Column(name = "privacy_url", length = 500)
    private String privacyUrl;

    @Column(name = "maintenance_mode", nullable = false)
    @Builder.Default
    private Boolean maintenanceMode = false;

    /** Master switch for the community feed, follows and statuses. When false the app hides them and the API rejects them. */
    @Column(name = "community_enabled", nullable = false)
    @Builder.Default
    private Boolean communityEnabled = true;

    /** Seasonal Winter & New Year theme (snowfall, snow-capped logo, festive banner). */
    @Column(name = "winter_theme_enabled", nullable = false)
    @Builder.Default
    private Boolean winterThemeEnabled = true;

    /** Seasonal Snow Catch mini-game entry point and screen. */
    @Column(name = "winter_game_enabled", nullable = false)
    @Builder.Default
    private Boolean winterGameEnabled = true;

    @Column(name = "google_maps_api_key", length = 200)
    private String googleMapsApiKey;

    @Column(name = "developer_upi_id", length = 100)
    @Builder.Default
    private String developerUpiId = "mateeazy.dev@upi";

    @Column(name = "developer_qr_code_url", columnDefinition = "TEXT")
    private String developerQrCodeUrl;

    @Column(name = "developer_support_note", columnDefinition = "TEXT")
    @Builder.Default
    private String developerSupportNote = "Made with ❤️ for flatmates everywhere. If MateEazy helped you find a home, buy the developer a coffee!";

    /** Rupees prefilled in the payment app for "Buy me a coffee"; NULL leaves the amount blank. */
    @Column(name = "developer_upi_amount")
    private Integer developerUpiAmount;

    /** Payment note handed to the UPI app; NULL uses the app's default wording. */
    @Column(name = "developer_upi_note", length = 80)
    private String developerUpiNote;

    /** Days a self-deleted account sits in PENDING_DELETION before AccountPurgeScheduler purges it. */
    @Column(name = "deletion_grace_period_days", nullable = false)
    @Builder.Default
    private Integer deletionGracePeriodDays = 30;

    /** Active dynamic launcher icon name (e.g. "default", "diwali"). */
    @Column(name = "active_icon", length = 50)
    @Builder.Default
    private String activeIcon = "default";

    /** Latest published build number on Google Play (e.g. 7). */
    @Column(name = "latest_build_number", nullable = false)
    @Builder.Default
    private Integer latestBuildNumber = 7;

    /** Minimum supported build number required to use the app (e.g. 5). Builds below this are force-updated. */
    @Column(name = "min_supported_build_number", nullable = false)
    @Builder.Default
    private Integer minSupportedBuildNumber = 5;

    /** Short release notes to display in the in-app update sheet. */
    @Column(name = "release_notes", columnDefinition = "TEXT")
    @Builder.Default
    private String releaseNotes = "New features, bug fixes, and performance improvements.";

    /** Deep-link or Play Store URL to open when user taps "Update now". */
    @Column(name = "update_url", length = 500)
    @Builder.Default
    private String updateUrl = "https://play.google.com/store/apps/details?id=com.mateeazy.app";

    @UpdateTimestamp
    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;
}
