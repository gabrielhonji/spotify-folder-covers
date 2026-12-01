package app.folderenhancer.android;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

final class ZipDirectory {
    private static final int END = 0x06054b50;
    private static final int CENTRAL = 0x02014b50;

    private ZipDirectory() {}

    // ZipFile exposes the payload and CRC but omits Unix file types and disk metadata.
    static void checkFiles(File archive) throws IOException {
        try (RandomAccessFile zip = new RandomAccessFile(archive, "r")) {
            long end = findEnd(zip);
            zip.seek(end + 4);
            if (u16(zip) != 0 || u16(zip) != 0) throw CoverArchive.invalid();
            int count = u16(zip);
            if (count < 1 || count > CoverArchive.MAX_COVERS + 1 || u16(zip) != count) {
                throw CoverArchive.invalid();
            }
            long size = u32(zip);
            long offset = u32(zip);
            if (offset + size != end) throw CoverArchive.invalid();
            zip.seek(offset);
            for (int i = 0; i < count; i++) {
                if (zip.getFilePointer() + 46 > end || u32(zip) != CENTRAL) throw CoverArchive.invalid();
                int creator = u16(zip) >>> 8;
                u16(zip); // Version required.
                int flags = u16(zip);
                if ((flags & 0x41) != 0) throw CoverArchive.invalid();
                zip.skipBytes(18);
                int name = u16(zip);
                int extra = u16(zip);
                int comment = u16(zip);
                if (u16(zip) != 0) throw CoverArchive.invalid();
                u16(zip); // Internal attributes.
                long attributes = u32(zip);
                int type = (int) ((attributes >>> 16) & 0xf000);
                if ((attributes & 0x10) != 0 || type == 0xa000
                        || ((creator == 3 || creator == 19) && type != 0 && type != 0x8000)) {
                    throw CoverArchive.invalid();
                }
                long local = u32(zip);
                long next = zip.getFilePointer() + name + extra + comment;
                if (local >= offset || next > end) throw CoverArchive.invalid();
                zip.seek(next);
            }
            if (zip.getFilePointer() != end) throw CoverArchive.invalid();
        }
    }

    private static long findEnd(RandomAccessFile zip) throws IOException {
        long length = zip.length();
        long first = Math.max(0, length - 65557);
        for (long position = length - 22; position >= first; position--) {
            zip.seek(position);
            if (u32(zip) != END) continue;
            zip.seek(position + 20);
            if (position + 22 + u16(zip) == length) return position;
        }
        throw CoverArchive.invalid();
    }

    private static int u16(RandomAccessFile input) throws IOException {
        return Short.toUnsignedInt(Short.reverseBytes(input.readShort()));
    }

    private static long u32(RandomAccessFile input) throws IOException {
        return Integer.toUnsignedLong(Integer.reverseBytes(input.readInt()));
    }
}
