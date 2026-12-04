package cfucli.relay;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One line-for-line request path to a local store: a socket ({@link LocalConn}) or a warren
 *  subchannel ({@link SubchannelConn}). Used by one thread at a time; any failure closes it. */
interface WireConn extends AutoCloseable {

    JsonNode call(ObjectNode req, Duration timeout);

    boolean alive();

    @Override
    void close();
}
