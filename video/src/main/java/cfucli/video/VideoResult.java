package cfucli.video;

import datapotter.datahelper.Data;

/** What a recording made: the file, how, and how long. {@code notes} says why a better encoder was not used. */
@Data
public final class VideoResult extends VideoResult_A {
    String file;
    String encoder;
    String capture;
    Integer width;
    Integer height;
    Integer fps;
    Long frames = 0L;
    Double seconds = 0.0;
    Long bytes = 0L;
    String startedAt;
    String notes = "";
    String error;
}
