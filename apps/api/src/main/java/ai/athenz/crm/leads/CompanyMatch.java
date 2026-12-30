package ai.athenz.crm.leads;

public final class CompanyMatch {
    private CompanyMatch() {}

    // A single insertion, deletion, substitution, or adjacent transposition.
    // The SQL caller narrows the candidate set by company prefix and tenant.
    public static boolean nearby(String original,String candidate) {
        int[] first = original.codePoints().toArray();
        int[] second = candidate.codePoints().toArray();
        if (Math.min(first.length,second.length)<6 || Math.abs(first.length-second.length)>1) return false;
        if (first.length>second.length) return nearby(candidate,original);
        int mismatch = 0;
        while (mismatch<first.length && first[mismatch]==second[mismatch]) mismatch++;
        if (first.length==second.length) {
            if (mismatch==first.length) return false;
            if (sameSuffix(first,mismatch+1,second,mismatch+1)) return true;
            return mismatch+1<first.length
                && first[mismatch]==second[mismatch+1] && first[mismatch+1]==second[mismatch]
                && sameSuffix(first,mismatch+2,second,mismatch+2);
        }
        return sameSuffix(first,mismatch,second,mismatch+1);
    }

    private static boolean sameSuffix(int[] first,int i,int[] second,int j) {
        while (i<first.length) {
            if (first[i++]!=second[j++]) return false;
        }
        return true;
    }
}
