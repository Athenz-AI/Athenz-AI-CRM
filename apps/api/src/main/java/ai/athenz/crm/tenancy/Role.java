package ai.athenz.crm.tenancy;

public enum Role {
    OWNER, ADMIN, MANAGER, REP, DELIVERY, READ_ONLY;

    public boolean canAccessLeads() {
        return switch (this) {
            case OWNER, ADMIN, MANAGER, REP -> true;
            case DELIVERY, READ_ONLY -> false;
        };
    }

    public boolean canMergeLeads() {
        return managesTeam();
    }

    public boolean managesTeam() {
        return this == OWNER || this == ADMIN;
    }

    boolean manages(Role target) {
        return managesTeam() && target != OWNER && (this == OWNER || target != ADMIN);
    }
}
