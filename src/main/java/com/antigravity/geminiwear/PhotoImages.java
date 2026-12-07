package com.antigravity.geminiwear;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.util.Size;

import java.io.IOException;

final class PhotoImages {
    static Bitmap decode(ContentResolver resolver, Uri uri, int maxEdge) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            Size size = info.getSize();
            int longestEdge = Math.max(size.getWidth(), size.getHeight());
            if (longestEdge > maxEdge) {
                float scale = (float) maxEdge / longestEdge;
                decoder.setTargetSize(Math.max(1, Math.round(size.getWidth() * scale)),
                        Math.max(1, Math.round(size.getHeight() * scale)));
            }
        });
    }
}
