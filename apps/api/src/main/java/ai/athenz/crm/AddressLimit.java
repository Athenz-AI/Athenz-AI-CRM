package ai.athenz.crm;

import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;

/** Fixed one-minute windows for requests that have no signed-in session yet. */
final class AddressLimit {
    private static final int MAX_ADDRESSES=10000;
    private final int limit;
    private final String header;
    private final Map<String,Integer> counts=new HashMap<>();
    private long window;

    AddressLimit(int limit,String header) {
        this.limit=limit;
        this.header=header;
    }

    synchronized boolean allow(HttpServletRequest request,long minute) {
        if(window!=minute) { counts.clear(); window=minute; }
        String address=address(request);
        // A flood of new addresses shares one bucket instead of growing memory.
        if(!counts.containsKey(address)&&counts.size()>=MAX_ADDRESSES) address="overflow";
        return counts.merge(address,1,Integer::sum)<=limit;
    }

    /** The header counts only from the local tunnel. Anyone else could forge it. */
    private String address(HttpServletRequest request) {
        String peer=request.getRemoteAddr();
        boolean local=peer!=null&&(peer.equals("127.0.0.1")||peer.equals("::1")||peer.equals("0:0:0:0:0:0:0:1"));
        String forwarded=local&&!header.isBlank()?request.getHeader(header):null;
        String address=forwarded!=null&&forwarded.matches("[0-9a-fA-F:.]{3,45}")?forwarded.toLowerCase(java.util.Locale.ROOT):String.valueOf(peer);
        if(!address.contains(":")) return address;
        // One IPv6 customer usually controls a whole /64.
        try {
            byte[] bytes=java.net.InetAddress.getByName(address).getAddress();
            return bytes.length==16?java.util.HexFormat.of().formatHex(bytes,0,8):address;
        } catch(java.net.UnknownHostException invalid) { return "invalid"; }
    }
}
