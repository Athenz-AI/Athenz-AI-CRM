package ai.athenz.crm.audit;

/** Lets import tests check that exported cells come back unchanged. */
public final class CsvProbe {
    private CsvProbe() {}
    public static String cell(String value) { return DataService.cell(value); }
}
