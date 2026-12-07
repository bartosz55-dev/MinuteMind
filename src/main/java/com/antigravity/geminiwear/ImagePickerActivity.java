package com.antigravity.geminiwear;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.text.format.DateFormat;
import android.util.LruCache;
import android.util.Size;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class ImagePickerActivity extends Activity {
    private static final int REQ_MEDIA_PERMISSION = 2001;
    private static final int REQ_DOCUMENT = 2002;

    private record Photo(Uri uri, String name, long added) {}

    private final ExecutorService media = Executors.newFixedThreadPool(2);
    private final LruCache<Uri, Bitmap> thumbnails = new LruCache<>(24);
    private List<Photo> photos = List.of();
    private GridView grid;
    private PhotoAdapter adapter;
    private TextView status;
    private View gallery, preview;
    private ImageView previewImage;
    private TextView previewStatus;
    private Button attach, access;
    private int galleryGeneration;
    private int previewGeneration;
    private Future<?> previewLoad;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_image_picker);
        WatchTheme theme = WatchTheme.load(this);
        getWindow().getDecorView().setBackground(theme.backdrop(this));
        gallery = findViewById(R.id.photoGallery);
        preview = findViewById(R.id.photoPreview);
        grid = findViewById(R.id.photoGrid);
        status = findViewById(R.id.galleryStatus);
        previewImage = findViewById(R.id.previewImage);
        previewStatus = findViewById(R.id.previewStatus);
        attach = findViewById(R.id.btnAttachPhoto);
        access = findViewById(R.id.btnGalleryAccess);
        adapter = new PhotoAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, row, position, id) -> showPreview(photos.get(position)));
        grid.setRecyclerListener(row -> {
            if (row.getTag() instanceof ThumbnailRequest request) request.cancel();
        });
        access.setOnClickListener(v -> requestPhotoPermissions());
        Button files = findViewById(R.id.btnGalleryFiles);
        files.setVisibility(documentIntent().resolveActivity(getPackageManager()) != null ? View.VISIBLE : View.GONE);
        files.setOnClickListener(v -> openDocument());
        findViewById(R.id.btnBackToPhotos).setOnClickListener(v -> closePreview());
        theme.stylePrimary(attach);
        theme.stylePrimary(access);
    }

    @Override protected void onResume() {
        super.onResume();
        if (preview.getVisibility() != View.VISIBLE) refreshGallery();
    }

    private boolean hasFullAccess() {
        return granted(Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE);
    }

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPhotoPermissions() {
        String[] permissions;
        if (Build.VERSION.SDK_INT >= 34) {
            permissions = new String[]{Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        } else if (Build.VERSION.SDK_INT >= 33) {
            permissions = new String[]{Manifest.permission.READ_MEDIA_IMAGES};
        } else {
            permissions = new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        }
        requestPermissions(permissions, REQ_MEDIA_PERMISSION);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != REQ_MEDIA_PERMISSION) return;
        thumbnails.evictAll();
        refreshGallery();
        if (!hasFullAccess() && !hasPartialAccess() && results.length > 0) {
            Toast.makeText(this, R.string.gallery_permission_hint, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean hasPartialAccess() {
        return Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
    }

    private void refreshGallery() {
        int generation = ++galleryGeneration;
        boolean full = hasFullAccess();
        boolean partial = hasPartialAccess();
        access.setVisibility(full ? View.GONE : View.VISIBLE);
        access.setText(partial ? R.string.gallery_change_access : R.string.gallery_grant_access);
        if (!full && !partial) {
            showPhotos(List.of(), R.string.gallery_permission_hint);
            return;
        }
        if (photos.isEmpty()) showPhotos(List.of(), R.string.gallery_loading);
        media.execute(() -> {
            List<Photo> items = new ArrayList<>();
            int emptyMessage = R.string.gallery_empty;
            Uri collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            String[] columns = {MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.DATE_ADDED};
            try (Cursor cursor = getContentResolver().query(collection, columns, null, null,
                    MediaStore.Images.Media.DATE_ADDED + " DESC, " + MediaStore.Images.Media._ID + " DESC")) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        String name = cursor.getString(1);
                        items.add(new Photo(ContentUris.withAppendedId(collection, cursor.getLong(0)),
                                name == null || name.isEmpty() ? getString(R.string.gallery_photo) : name,
                                cursor.getLong(2) * 1000));
                    }
                }
            } catch (RuntimeException e) {
                emptyMessage = R.string.gallery_read_failed;
                items.clear();
            }
            int message = emptyMessage;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || galleryGeneration != generation) return;
                showPhotos(items, message);
            });
        });
    }

    private void showPhotos(List<Photo> items, int emptyMessage) {
        photos = items;
        adapter.notifyDataSetChanged();
        grid.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        status.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        status.setText(emptyMessage);
    }

    private Intent documentIntent() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
    }

    private void openDocument() {
        try {
            startActivityForResult(documentIntent(), REQ_DOCUMENT);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.gallery_read_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DOCUMENT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            showPreview(new Photo(data.getData(), getString(R.string.gallery_photo), 0));
        }
    }

    private void showPreview(Photo photo) {
        int generation = ++previewGeneration;
        gallery.setVisibility(View.GONE);
        preview.setVisibility(View.VISIBLE);
        previewImage.setImageDrawable(null);
        previewImage.setContentDescription(photo.name());
        previewStatus.setText(R.string.gallery_loading);
        previewStatus.setVisibility(View.VISIBLE);
        attach.setEnabled(false);
        attach.setOnClickListener(v -> {
            setResult(RESULT_OK, new Intent().setData(photo.uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            finish();
        });
        previewLoad = media.submit(() -> {
            Bitmap decoded = null;
            try {
                decoded = PhotoImages.decode(getContentResolver(), photo.uri(), 480);
            } catch (IOException | RuntimeException ignored) {
                // A stale or inaccessible photo leaves the user in the preview with a back action.
            }
            Bitmap image = decoded;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != previewGeneration) return;
                if (image == null) {
                    previewStatus.setText(R.string.gallery_read_failed);
                } else {
                    previewImage.setImageBitmap(image);
                    previewStatus.setVisibility(View.GONE);
                    attach.setEnabled(true);
                }
            });
        });
    }

    private void closePreview() {
        previewGeneration++;
        if (previewLoad != null) previewLoad.cancel(true);
        previewImage.setImageDrawable(null);
        preview.setVisibility(View.GONE);
        gallery.setVisibility(View.VISIBLE);
    }

    @Override public void onBackPressed() {
        if (preview.getVisibility() == View.VISIBLE) closePreview();
        else super.onBackPressed();
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (grid.isShown() && event.getAction() == MotionEvent.ACTION_SCROLL
                && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            float factor = ViewConfiguration.get(this).getScaledVerticalScrollFactor();
            grid.smoothScrollBy(Math.round(-event.getAxisValue(MotionEvent.AXIS_SCROLL) * factor), 90);
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override protected void onDestroy() {
        media.shutdownNow();
        thumbnails.evictAll();
        super.onDestroy();
    }

    private record ThumbnailRequest(CancellationSignal signal, Future<?> task) {
        void cancel() {
            signal.cancel();
            task.cancel(false);
        }
    }

    private final class PhotoAdapter extends BaseAdapter {
        @Override public int getCount() { return photos.size(); }
        @Override public Photo getItem(int position) { return photos.get(position); }
        @Override public long getItemId(int position) { return ContentUris.parseId(getItem(position).uri()); }
        @Override public boolean hasStableIds() { return true; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            View row = recycled != null ? recycled : getLayoutInflater().inflate(R.layout.item_image, parent, false);
            if (row.getTag() instanceof ThumbnailRequest request) request.cancel();
            Photo photo = getItem(position);
            ImageView image = row.findViewById(R.id.ivThumb);
            String date = photo.added() > 0 ? DateFormat.getDateFormat(ImagePickerActivity.this).format(new Date(photo.added())) : "";
            row.setContentDescription(date.isEmpty() ? photo.name() : photo.name() + ", " + date);
            image.setTag(photo.uri());
            Bitmap cached = thumbnails.get(photo.uri());
            if (cached != null) {
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setImageBitmap(cached);
                row.setTag(null);
            } else {
                image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                image.setImageResource(R.drawable.ic_image);
                CancellationSignal signal = new CancellationSignal();
                Future<?> task = media.submit(() -> loadThumbnail(photo.uri(), signal, image));
                row.setTag(new ThumbnailRequest(signal, task));
            }
            return row;
        }

        private void loadThumbnail(Uri uri, CancellationSignal signal, ImageView image) {
            try {
                Bitmap thumbnail = getContentResolver().loadThumbnail(uri, new Size(192, 192), signal);
                if (signal.isCanceled()) return;
                thumbnails.put(uri, thumbnail);
                runOnUiThread(() -> {
                    if (!isDestroyed() && !signal.isCanceled() && uri.equals(image.getTag())) {
                        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        image.setImageBitmap(thumbnail);
                    }
                });
            } catch (IOException | RuntimeException ignored) {
                // Keep the placeholder when MediaStore no longer has the file.
            }
        }
    }
}
