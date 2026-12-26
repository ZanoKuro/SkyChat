package dev.zanokuro.skychat.model;

/**
 * Normalized screen bounds for a HUD chat window, stored as ratios in {@code [0.0f, 1.0f]}
 * so layouts scale cleanly across resolutions and GUI scales.
 *
 * @param xRatio      normalized left position ({@code 0.0f} to {@code 1.0f - widthRatio})
 * @param yRatio      normalized top position ({@code 0.0f} to {@code 1.0f - heightRatio})
 * @param widthRatio  normalized width ({@code MIN_WIDTH_RATIO} to {@code 1.0f})
 * @param heightRatio normalized height ({@code MIN_HEIGHT_RATIO} to {@code 1.0f})
 */
public record WindowBounds(
		float xRatio,
		float yRatio,
		float widthRatio,
		float heightRatio
) {
	public static final float MIN_WIDTH_RATIO = 0.12f;
	public static final float MIN_HEIGHT_RATIO = 0.10f;

	public WindowBounds {
		widthRatio = clamp(widthRatio, MIN_WIDTH_RATIO, 1.0f);
		heightRatio = clamp(heightRatio, MIN_HEIGHT_RATIO, 1.0f);
		xRatio = clamp(xRatio, 0.0f, 1.0f - widthRatio);
		yRatio = clamp(yRatio, 0.0f, 1.0f - heightRatio);
	}

	public int pixelX(int screenWidth) {
		return Math.round(xRatio * Math.max(0, screenWidth));
	}

	public int pixelY(int screenHeight) {
		return Math.round(yRatio * Math.max(0, screenHeight));
	}

	public int pixelWidth(int screenWidth) {
		return Math.max(1, Math.round(widthRatio * Math.max(0, screenWidth)));
	}

	public int pixelHeight(int screenHeight) {
		return Math.max(1, Math.round(heightRatio * Math.max(0, screenHeight)));
	}

	/**
	 * Checks whether the given screen-space mouse coordinates fall inside this window.
	 */
	public boolean contains(double mouseX, double mouseY, int screenWidth, int screenHeight) {
		int x = pixelX(screenWidth);
		int y = pixelY(screenHeight);
		int w = pixelWidth(screenWidth);
		int h = pixelHeight(screenHeight);
		return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
	}

	/**
	 * Returns a new {@link WindowBounds} moved by pixel deltas on the given screen dimensions.
	 */
	public WindowBounds translatedByPixels(double dx, double dy, int screenWidth, int screenHeight) {
		if (screenWidth <= 0 || screenHeight <= 0) {
			return this;
		}
		return new WindowBounds(
				xRatio + (float) (dx / screenWidth),
				yRatio + (float) (dy / screenHeight),
				widthRatio,
				heightRatio
		);
	}

	/**
	 * Returns a new {@link WindowBounds} resized by pixel deltas on the given screen dimensions.
	 */
	public WindowBounds resizedByPixels(double dw, double dh, int screenWidth, int screenHeight) {
		if (screenWidth <= 0 || screenHeight <= 0) {
			return this;
		}
		float maxW = Math.max(MIN_WIDTH_RATIO, 1.0f - xRatio);
		float maxH = Math.max(MIN_HEIGHT_RATIO, 1.0f - yRatio);
		return new WindowBounds(
				xRatio,
				yRatio,
				clamp(widthRatio + (float) (dw / screenWidth), MIN_WIDTH_RATIO, maxW),
				clamp(heightRatio + (float) (dh / screenHeight), MIN_HEIGHT_RATIO, maxH)
		);
	}

	private static float clamp(float value, float min, float max) {
		if (Float.isNaN(value)) {
			return min;
		}
		return Math.max(min, Math.min(max, value));
	}
}
