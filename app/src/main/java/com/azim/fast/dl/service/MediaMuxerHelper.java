package com.azim.fast.dl.service;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Locale;

public final class MediaMuxerHelper {

    private static final int MIN_SAMPLE_BUFFER_BYTES = 2 * 1024 * 1024; // 2 MB handles 4K/60fps IDR frames

    private MediaMuxerHelper() {}

    public static void muxVideoAndAudio(File videoFile, File audioFile, File outputMp4) throws IOException {
        MediaExtractor videoExtractor = new MediaExtractor();
        MediaExtractor audioExtractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            videoExtractor.setDataSource(videoFile.getAbsolutePath());
            audioExtractor.setDataSource(audioFile.getAbsolutePath());

            int videoTrackIndex = selectTrack(videoExtractor, "video/");
            int audioTrackIndex = selectTrack(audioExtractor, "audio/");
            if (videoTrackIndex < 0 || audioTrackIndex < 0) {
                throw new IOException("Missing video or audio track for muxing");
            }

            videoExtractor.selectTrack(videoTrackIndex);
            audioExtractor.selectTrack(audioTrackIndex);

            MediaFormat videoFormat = videoExtractor.getTrackFormat(videoTrackIndex);
            MediaFormat audioFormat = audioExtractor.getTrackFormat(audioTrackIndex);

            String vMime = videoFormat.getString(MediaFormat.KEY_MIME);
            String aMime = audioFormat.getString(MediaFormat.KEY_MIME);
            String vLow = vMime != null ? vMime.toLowerCase(Locale.US) : "";
            String aLow = aMime != null ? aMime.toLowerCase(Locale.US) : "";

            // Strict guard: MediaMuxer MPEG_4 only accepts H.264/HEVC + AAC; route VP9/AV1/Opus cleanly to FFmpeg
            boolean videoMp4Compatible = vLow.equals("video/avc") || vLow.equals("video/hevc");
            boolean audioMp4Compatible = aLow.equals("audio/mp4a-latm");
            if (!videoMp4Compatible || !audioMp4Compatible) {
                throw new IOException("Incompatible codecs for MP4 MediaMuxer (" + vLow + " + " + aLow + ")");
            }

            int maxInput = MIN_SAMPLE_BUFFER_BYTES;
            if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                maxInput = Math.max(maxInput, videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
            }
            if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                maxInput = Math.max(maxInput, audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
            }

            muxer = new MediaMuxer(outputMp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                muxer.setOrientationHint(videoFormat.getInteger(MediaFormat.KEY_ROTATION));
            }
            int muxVideoTrack = muxer.addTrack(videoFormat);
            int muxAudioTrack = muxer.addTrack(audioFormat);
            muxer.start();

            ByteBuffer buffer = ByteBuffer.allocateDirect(maxInput);
            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

            copySamples(videoExtractor, muxer, muxVideoTrack, buffer, bufferInfo);
            copySamples(audioExtractor, muxer, muxAudioTrack, buffer, bufferInfo);

            muxer.stop();
        } catch (Throwable t) {
            if (outputMp4.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outputMp4.delete();
            }
            throw new IOException("Muxing failed: " + t.getMessage(), t);
        } finally {
            try { videoExtractor.release(); } catch (Throwable ignored) {}
            try { audioExtractor.release(); } catch (Throwable ignored) {}
            if (muxer != null) {
                try { muxer.release(); } catch (Throwable ignored) {}
            }
        }
    }

    private static int selectTrack(MediaExtractor extractor, String mimePrefix) {
        int count = extractor.getTrackCount();
        for (int i = 0; i < count; i++) {
            MediaFormat fmt = extractor.getTrackFormat(i);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(mimePrefix)) {
                return i;
            }
        }
        return -1;
    }

    private static void copySamples(
            MediaExtractor extractor,
            MediaMuxer muxer,
            int muxTrackIndex,
            ByteBuffer buffer,
            MediaCodec.BufferInfo info
    ) {
        long lastPts = -1L;
        while (true) {
            buffer.clear();
            int size = extractor.readSampleData(buffer, 0);
            if (size < 0) break;
            info.offset = 0;
            info.size = size;
            long pts = Math.max(0L, extractor.getSampleTime());
            if (pts < lastPts) {
                pts = lastPts;
            }
            lastPts = pts;
            info.presentationTimeUs = pts;
            int sampleFlags = extractor.getSampleFlags();
            int codecFlags = 0;
            if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                codecFlags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
            }
            if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                codecFlags |= MediaCodec.BUFFER_FLAG_PARTIAL_FRAME;
            }
            info.flags = codecFlags;
            muxer.writeSampleData(muxTrackIndex, buffer, info);
            extractor.advance();
        }
    }
}
