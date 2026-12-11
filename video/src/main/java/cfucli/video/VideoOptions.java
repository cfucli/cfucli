package cfucli.video;

import module java.base;
import datapotter.datahelper.Data;

/** What a recording is asked for. Everything has a default, so an empty one records the screen at 8 frames a second
 *  into the default folder with the best encoder this machine has. */
@Data
public final class VideoOptions extends VideoOptions_A {
    /** Folder for the file; null means {@link VideoFiles#defaultFolder()}. */
    String folder;
    /** Who this machine is in the session, for the file name: here, host, viewer. */
    String role = "here";
    Integer fps = 8;
    /** A wider screen is recorded at half size (a Retina or 4K screen at full size makes a heavy file for a tutorial). */
    Integer maxWidth = 2000;
    /** auto, media-foundation, avfoundation, ffmpeg or mjpeg-avi. */
    String encoder = "auto";
    /** Shown as a card over the whole frame for the first seconds; lines after the first are smaller. */
    String title;
    Integer titleSeconds = 5;
    /** A bar along the bottom for as long as it is set. */
    String caption;
    /** Stops by itself after this long, so a forgotten recording cannot fill the disk. */
    Integer maxMinutes = 240;
    /** An exact file to write instead of a name in the folder; .mp4 (an encoder that makes AVI only is then not used). */
    String file;
    /** True gives the file an AAC narration track and makes addNarration work (Windows: Media Foundation; elsewhere ffmpeg). */
    Boolean audio = false;
    /** Record only this rectangle of the screen, in physical pixels: set all four, or none. */
    Integer cropX;
    Integer cropY;
    Integer cropWidth;
    Integer cropHeight;
}
