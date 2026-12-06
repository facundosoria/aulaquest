package com.utn.tpi.roadmap.common.security;

/** Service scopes accepted by Roadmap endpoints. */
public final class RoadmapServiceScopes {

    /** Reads eligibility for a challenge attempt. */
    public static final String GATE_READ = "roadmap.gate.read";

    /** Reads aggregate cohort progress. */
    public static final String PROGRESS_READ = "roadmap.progress.read";

    /** Reads an individual student's health summary. */
    public static final String HEALTH_READ = "roadmap.health.read";

    /** Reads a challenge's cohort availability window. */
    public static final String RESTRICTIONS_READ = "roadmap.restrictions.read";

    /** Reads the robot skin a student has equipped. */
    public static final String ROBOT_SKIN_READ = "roadmap.robot-skins.read";

    /** Equips a robot skin for a student. */
    public static final String ROBOT_SKIN_WRITE = "roadmap.robot-skins.write";

    private RoadmapServiceScopes() {
        // Constants only.
    }
}
