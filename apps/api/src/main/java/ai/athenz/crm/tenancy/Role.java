package ai.athenz.crm.tenancy;

enum Role {
    OWNER, ADMIN, MANAGER, REP, DELIVERY, READ_ONLY;

    boolean managesTeam() {
        return this == OWNER || this == ADMIN;
    }

    boolean manages(Role target) {
        return managesTeam() && target != OWNER && (this == OWNER || target != ADMIN);
    }
}
