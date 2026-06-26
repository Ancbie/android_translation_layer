package android.atl;

import android.util.Slog;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Parse made to determine the default SDK_INT to use for a given apk,
 * so almost no Android classes can be used there.
 */
public final class EarlyPackageParser {
	private static final String TAG = "EarlyPackageParser";
	private static final String ANDROID_MANIFEST_FILENAME = "AndroidManifest.xml";
	public static final short RES_XML_TYPE = 0x0003;
	public static final short RES_XML_START_ELEMENT_TYPE = 0x0102;
	public static final short RES_XML_RESOURCE_MAP_TYPE = 0x0180;
	private static final int ATTR_MIN_SDK_VERSION = 0x0101020c;

	private EarlyPackageParser() {}

	public static int parseMinSdkInt(File apk, int def) {
		try (ZipFile zipFile = new ZipFile(apk)) {
			ZipEntry zipEntry = zipFile.getEntry(ANDROID_MANIFEST_FILENAME);
			ByteBuffer byteBuffer;
			try (InputStream inputStream = zipFile.getInputStream(zipEntry)) {
				byteBuffer = streamToByteBuffer(inputStream).order(ByteOrder.LITTLE_ENDIAN);
			}
			short type = byteBuffer.getShort();
			if (type != RES_XML_TYPE)
				return def;
			byteBuffer.position(8);
			int minSdkStringIndex = -1;
			while (byteBuffer.remaining() >= 8) {
				int chunkStart = byteBuffer.position();
				short chunkType = byteBuffer.getShort();
				short chunkHeaderSize = byteBuffer.getShort();
				int chunkSize = byteBuffer.getInt();
				if (chunkSize < chunkHeaderSize || chunkStart + chunkSize > byteBuffer.capacity()) {
					break;
				}
				if (chunkType == RES_XML_RESOURCE_MAP_TYPE) {
					int numResIds = (chunkSize - chunkHeaderSize) / 4;
					byteBuffer.position(chunkStart + chunkHeaderSize);

					for (int i = 0; i < numResIds; i++) {
						if (byteBuffer.remaining() < 4)
							break;
						int resId = byteBuffer.getInt();
						if (resId == ATTR_MIN_SDK_VERSION) {
							minSdkStringIndex = i;
						}
					}
				} else if (chunkType == RES_XML_START_ELEMENT_TYPE) {
					if (minSdkStringIndex != -1) {
						int extOffset = chunkStart + 16;
						if (extOffset + 14 <= byteBuffer.capacity()) {
							byteBuffer.position(extOffset + 8);
							short attrStart = byteBuffer.getShort();
							short attrSize = byteBuffer.getShort();
							short attrCount = byteBuffer.getShort();
							int attrBase = extOffset + attrStart;
							for (int i = 0; i < attrCount; i++) {
								int attrOffset = attrBase + (i * attrSize);
								if (attrOffset + 20 > byteBuffer.capacity())
									break;
								byteBuffer.position(attrOffset + 4);
								int attrName = byteBuffer.getInt();
								if (attrName == minSdkStringIndex) {
									byteBuffer.position(attrOffset + 15);
									byte dataType = byteBuffer.get();
									if (dataType >= 0x10 && dataType <= 0x1F) {
										return byteBuffer.getInt();
									} else {
										Slog.w(TAG, "Package is using a preview SDK!");
										return def;
									}
								}
							}
						}
					}
				}
				byteBuffer.position(chunkStart + chunkSize);
			}
			Slog.w(TAG, "Failed to pre-parse the package!");
		} catch (Exception e) {
			Slog.w(TAG, "Failed to pre-parse the package!", e);
		}
		return def;
	}

	private static ByteBuffer streamToByteBuffer(InputStream is) throws Exception {
		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		byte[] chunk = new byte[8192];
		int bytesRead;
		while ((bytesRead = is.read(chunk)) != -1) {
			outputStream.write(chunk, 0, bytesRead);
		}
		return ByteBuffer.wrap(outputStream.toByteArray());
	}
}
