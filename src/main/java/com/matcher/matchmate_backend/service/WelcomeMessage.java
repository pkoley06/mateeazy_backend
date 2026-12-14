package com.matcher.matchmate_backend.service;

/**
 * Who the Team's first message is for, with the wording used until an admin changes it. The text
 * carries the instructions on its own: apps before 1.1.13 don't draw the button under it.
 * {@code {name}} becomes the person's first name.
 */
public enum WelcomeMessage {

    ROOM("""
            Welcome to MateEazy, {name}! 👋

            You're looking for a room. Here's how to find a good one:

            1. Set your search area on Discover (your college or office works well).
            2. Open a room to see photos, rent and how well it fits you.
            3. Tap the heart to save it, or message the owner directly.
            4. Add your lifestyle answers in Profile so matches get better.

            New rooms are added often, so check back. Never pay a deposit before seeing the room.

            Reply here if you need any help.

            Thank you,
            MateEazy Team ❤️""",
            "/home", "Find rooms"),

    MATE("""
            Welcome to MateEazy, {name}! 👋

            You're looking for a flatmate. Here's how to find the right one:

            1. Set the area where you want to live on Discover.
            2. Look at flatmate profiles and check the lifestyle match.
            3. Say hello, then talk about budget, area and move-in date.
            4. Add your photo and lifestyle answers so people reply to you.

            Already found a place together, or have one? Tap "List a room" on Discover.

            Reply here if you need any help.

            Thank you,
            MateEazy Team ❤️""",
            "/home", "Find flatmates"),

    /** Someone with a room to fill, someone just looking, or someone who skipped the question. */
    OTHER("""
            Welcome to MateEazy, {name}! 👋

            Have a room to fill? Create it in under 2 minutes:

            1. Tap "List a room" on Discover, or go to Profile → My listings.
            2. Add bright, clear photos and a short video.
            3. Fill in rent, deposit, area and who you're looking for.
            4. Reply quickly to people who message you.

            Just looking? Browse Discover, save rooms you like and set your area to see what's near you.

            Reply here if you need any help.

            Thank you,
            MateEazy Team ❤️""",
            "/listings/new", "Create room");

    private final String text;
    private final String route;
    private final String button;

    WelcomeMessage(String text, String route, String button) {
        this.text = text;
        this.route = route;
        this.button = button;
    }

    public String text() {
        return text;
    }

    public String route() {
        return route;
    }

    public String button() {
        return button;
    }

    public static String fill(String text, String fullName) {
        String first = fullName == null ? "" : fullName.strip().split("\\s+")[0];
        return text.replace("{name}", first.isEmpty() ? "there" : first);
    }
}
