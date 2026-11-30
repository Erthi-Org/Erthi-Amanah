package com.erthi.amanah;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.ProxyFileDescriptorCallback;
import android.os.storage.StorageManager;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Runs in the independent Android test APK process, whose classpath is Android and Java. */
public final class RestoreLabDocumentsProvider extends DocumentsProvider {
    public static final String AUTHORITY = "com.erthi.amanah.restorelab.documents";
    public static final String ARCHIVE = "archive";
    public static final String PARTIAL = "partial";
    public static final String REMOVABLE = "removable";
    public static final String INTERRUPTED = "interrupted";
    private static final int PARTIAL_BYTES = 64;

    @Override public boolean onCreate() {
        return true;
    }

    @Override public Cursor queryRoots(String[] projection) {
        return new MatrixCursor(projection != null ? projection : new String[]{Root.COLUMN_ROOT_ID});
    }

    @Override public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        checkId(documentId);
        String[] columns = projection != null ? projection : new String[]{
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_FLAGS,
        };
        Object[] row = new Object[columns.length];
        for (int index = 0; index < columns.length; index++) {
            row[index] = switch (columns[index]) {
                case Document.COLUMN_DOCUMENT_ID -> documentId;
                case Document.COLUMN_DISPLAY_NAME -> documentId + ".wasi5bak";
                case Document.COLUMN_MIME_TYPE -> "application/octet-stream";
                case Document.COLUMN_SIZE -> documentFile(
                    INTERRUPTED.equals(documentId) ? ARCHIVE : documentId).length();
                case Document.COLUMN_FLAGS -> (PARTIAL.equals(documentId) || REMOVABLE.equals(documentId))
                    ? Document.FLAG_SUPPORTS_WRITE : 0;
                default -> null;
            };
        }
        MatrixCursor cursor = new MatrixCursor(columns);
        cursor.addRow(row);
        return cursor;
    }

    @Override public Cursor queryChildDocuments(String parentId, String[] projection, String sortOrder) {
        return new MatrixCursor(projection != null ? projection : new String[]{Document.COLUMN_DOCUMENT_ID});
    }

    @Override public ParcelFileDescriptor openDocument(String documentId, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        checkId(documentId);
        if (ARCHIVE.equals(documentId) && "r".equals(mode)) {
            return ParcelFileDescriptor.open(documentFile(ARCHIVE), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (INTERRUPTED.equals(documentId) && "r".equals(mode)) {
            return openPausedArchive();
        }
        if (REMOVABLE.equals(documentId)) {
            return openRemovableDocument(mode);
        }
        if (!PARTIAL.equals(documentId) || !mode.startsWith("w")) {
            throw new FileNotFoundException("Unsupported fixture access");
        }

        RandomAccessFile target = new RandomAccessFile(documentFile(PARTIAL), "rw");
        HandlerThread thread = new HandlerThread("restore-lab-document-writer");
        thread.start();
        try {
            target.setLength(0);
            StorageManager storage = Objects.requireNonNull(getContext()).getSystemService(StorageManager.class);
            return storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_WRITE_ONLY,
                new ProxyFileDescriptorCallback() {
                    @Override public long onGetSize() throws ErrnoException {
                        try {
                            return target.length();
                        } catch (IOException failure) {
                            throw new ErrnoException("fixture size", OsConstants.EIO, failure);
                        }
                    }

                    @Override public int onWrite(long offset, int size, byte[] data) throws ErrnoException {
                        int writable = (int) Math.max(0, Math.min(PARTIAL_BYTES - offset, size));
                        try {
                            target.seek(offset);
                            target.write(data, 0, writable);
                            target.getFD().sync();
                        } catch (IOException failure) {
                            throw new ErrnoException("fixture write", OsConstants.EIO, failure);
                        }
                        if (writable < size) {
                            throw new ErrnoException("fixture provider write interrupted", OsConstants.EIO);
                        }
                        return writable;
                    }

                    @Override public void onRelease() {
                        closeWriter(target, thread);
                    }
                }, new Handler(thread.getLooper()));
        } catch (IOException | RuntimeException failure) {
            closeWriter(target, thread);
            FileNotFoundException rejected = new FileNotFoundException("Unable to open the fixture destination");
            rejected.initCause(failure);
            throw rejected;
        }
    }

    /**
     * Android may deny a transferred descriptor for another UID's private external directory.
     * Keep the physical descriptor in its owning process and return a SAF proxy.
     */
    private ParcelFileDescriptor openRemovableDocument(String mode) throws FileNotFoundException {
        if (!"r".equals(mode) && !"wt".equals(mode)) {
            throw new FileNotFoundException("Unsupported removable document mode");
        }
        boolean writing = "wt".equals(mode);
        File backing = documentFile(REMOVABLE);
        RandomAccessFile target = new RandomAccessFile(backing, writing ? "rw" : "r");
        HandlerThread thread = new HandlerThread("restore-lab-removable");
        thread.start();
        try {
            if (writing) target.setLength(0);
            StorageManager storage = Objects.requireNonNull(getContext()).getSystemService(StorageManager.class);
            return storage.openProxyFileDescriptor(writing ? ParcelFileDescriptor.MODE_WRITE_ONLY
                    : ParcelFileDescriptor.MODE_READ_ONLY,
                new ProxyFileDescriptorCallback() {
                    @Override public long onGetSize() throws ErrnoException {
                        try {
                            return target.length();
                        } catch (IOException failure) {
                            throw new ErrnoException("removable size", OsConstants.EIO, failure);
                        }
                    }

                    @Override public int onRead(long offset, int size, byte[] data) throws ErrnoException {
                        try {
                            return Os.pread(target.getFD(), data, 0, size, offset);
                        } catch (IOException failure) {
                            throw new ErrnoException("removable read", OsConstants.EIO, failure);
                        }
                    }

                    @Override public int onWrite(long offset, int size, byte[] data) throws ErrnoException {
                        int written = 0;
                        try {
                            while (written < size) {
                                int count = Os.pwrite(target.getFD(), data, written, size - written, offset + written);
                                if (count == 0) throw new IOException("No progress writing destination");
                                written += count;
                            }
                            target.getFD().sync();
                            return written;
                        } catch (ErrnoException failure) {
                            if (failure.errno == OsConstants.ENOSPC) {
                                try (FileOutputStream report = new FileOutputStream(documentFile("destination-enospc"))) {
                                    String evidence = "KERNEL_ENOSPC device=" + Os.stat(backing.getAbsolutePath()).st_dev
                                        + " bytes=" + target.length() + "\n";
                                    report.write(evidence.getBytes(StandardCharsets.US_ASCII));
                                } catch (IOException | ErrnoException unavailable) {
                                    failure.addSuppressed(unavailable);
                                }
                            }
                            throw failure;
                        } catch (IOException failure) {
                            throw new ErrnoException("removable write", OsConstants.EIO, failure);
                        }
                    }

                    @Override public void onRelease() {
                        closeWriter(target, thread);
                    }
                }, new Handler(thread.getLooper()));
        } catch (IOException | RuntimeException failure) {
            closeWriter(target, thread);
            FileNotFoundException rejected = new FileNotFoundException("Unable to open removable destination");
            rejected.initCause(failure);
            throw rejected;
        }
    }

    private ParcelFileDescriptor openPausedArchive() throws FileNotFoundException {
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
            Thread writer = new Thread(() -> {
                try (RandomAccessFile archive = new RandomAccessFile(documentFile(ARCHIVE), "r");
                     FileOutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                    byte[] prefix = new byte[(int) Math.min(4_096, archive.length() / 2)];
                    archive.readFully(prefix);
                    output.write(prefix);
                    output.flush();
                    try (FileOutputStream marker = new FileOutputStream(documentFile("stream-pid"))) {
                        marker.write(Integer.toString(Process.myPid()).getBytes(StandardCharsets.US_ASCII));
                    }
                    new CountDownLatch(1).await(45, TimeUnit.SECONDS);
                } catch (IOException | InterruptedException ignored) {
                    // Closing the pipe unblocks the import if the host cannot stop this process.
                }
            }, "restore-lab-paused-reader");
            writer.start();
            return pipe[0];
        } catch (IOException failure) {
            FileNotFoundException rejected = new FileNotFoundException("Unable to open the paused fixture archive");
            rejected.initCause(failure);
            throw rejected;
        }
    }

    private static void closeWriter(RandomAccessFile target, HandlerThread thread) {
        try {
            target.close();
        } catch (IOException ignored) {
            // The fixture has already reported the write result to Android.
        } finally {
            thread.quitSafely();
        }
    }

    private static void checkId(String id) throws FileNotFoundException {
        if (!ARCHIVE.equals(id) && !PARTIAL.equals(id) && !INTERRUPTED.equals(id) && !REMOVABLE.equals(id)) {
            throw new FileNotFoundException("Unknown fixture");
        }
    }

    private File documentFile(String id) throws FileNotFoundException {
        if (REMOVABLE.equals(id)) {
            for (File directory : Objects.requireNonNull(getContext()).getExternalFilesDirs(null)) {
                if (directory != null && Environment.isExternalStorageRemovable(directory)
                        && !Environment.isExternalStorageEmulated(directory)
                        && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(directory))) {
                    return new File(directory, "destination-lab.wasi5bak");
                }
            }
            throw new FileNotFoundException("No mounted removable test volume");
        }
        return new File(Objects.requireNonNull(getContext()).getFilesDir(), id);
    }
}
