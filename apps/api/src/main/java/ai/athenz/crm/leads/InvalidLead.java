package ai.athenz.crm.leads;

final class InvalidLead extends RuntimeException {
    private static final long serialVersionUID = 1L;
    final String field;

    InvalidLead(String field,String message) {
        super(message);
        this.field = field;
    }
}
