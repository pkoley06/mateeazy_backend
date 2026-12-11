package com.matcher.matchmate_backend.model.enums.listing;

/** The lister's relation to the home, i.e. whether the seeker would live with them. */
public enum HostResidency {
    /** Lives in the home: they will be flatmates. */
    LIVES_HERE,
    /** Leaving; the seeker takes their place. */
    MOVING_OUT,
    /** Owns or manages the home and does not live in it. */
    OWNER
}
