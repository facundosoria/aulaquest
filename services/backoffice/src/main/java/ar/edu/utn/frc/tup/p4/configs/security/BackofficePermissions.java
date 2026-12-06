package ar.edu.utn.frc.tup.p4.configs.security;

/**
 * Backoffice permissions declared in {@code registry/services.yml}.
 * Codes follow {@code segment.entity.action}. Organization permissions require
 * an active organization context; platform permissions require a platform account.
 */
public final class BackofficePermissions {

    /** Run and view reports, templates, the teacher panel and KPIs (organization). */
    public static final String REPORTS_READ = "backoffice.reports.read";

    /**
     * Read the reports of every course of the organization, not only the own
     * courses (organization).
     */
    public static final String ORGANIZATION_REPORTS_READ = "backoffice.org-reports.read";

    /** Generate and download the period report of any organization (platform). */
    public static final String PLATFORM_ORGANIZATION_REPORTS_READ = "backoffice.platform-org-reports.read";

    /** Create, edit and delete templates and generate exports (organization). */
    public static final String REPORTS_WRITE = "backoffice.reports.write";

    /** List the performance alerts of the organization (organization). */
    public static final String ALERTS_READ = "backoffice.alerts.read";

    /** Notify an alert and create manual alerts, ADMIN and PROFESSOR (organization). */
    public static final String ALERTS_WRITE = "backoffice.alerts.write";

    /** View the administrative alert history and badges, ADMIN only (organization). */
    public static final String ALERT_HISTORY_READ = "backoffice.alert-history.read";

    /**
     * Evaluate, resolve and delete alerts and edit their thresholds, ADMIN only
     * (organization).
     */
    public static final String ALERT_MANAGEMENT_WRITE = "backoffice.alert-management.write";

    /** View the satisfaction indicators (organization). */
    public static final String CSAT_READ = "backoffice.csat.read";

    /** View the platform-wide satisfaction indicators, ADMIN only (organization). */
    public static final String CSAT_PLATFORM_READ = "backoffice.csat-platform.read";

    /** Read the report data contracts, ADMIN only (organization). */
    public static final String REPORT_CONTRACTS_READ = "backoffice.report-contracts.read";

    /** View the platform overview of the organization (organization). */
    public static final String OVERVIEW_READ = "backoffice.overview.read";

    /** View the freshness and ingestion statistics (organization). */
    public static final String INGESTION_READ = "backoffice.ingestion.read";

    /** View the administrative audit log of the active organization (organization). */
    public static final String AUDIT_READ = "backoffice.audit.read";

    /** Read the parameters of an organization and of its courses (organization). */
    public static final String PARAMETERS_READ = "backoffice.parameter.read";

    /** Edit parameter values for the active organization. */
    public static final String PARAMETERS_WRITE = "backoffice.parameters.write";

    /** Edit the system settings for the active organization. */
    public static final String SETTINGS_WRITE = "backoffice.settings.write";

    /** Manage the organization LLM configuration through T07. */
    public static final String LLM_WRITE = "backoffice.llm.write";

    /**
     * Manage the Git installation and repository of the active organization
     * (organization; ADMIN and ORG_ADMIN through the permission packs).
     */
    public static final String GIT_WRITE = "backoffice.git.write";

    /** Constants holder: it must not be instantiated. */
    private BackofficePermissions() {
    }
}
