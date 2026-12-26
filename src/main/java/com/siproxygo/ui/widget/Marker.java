package com.siproxygo.ui.widget;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Point;

import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.mylocation.SimpleLocationOverlay;

public class Marker extends SimpleLocationOverlay {
	private final GeoPoint position;
	private final Bitmap icon;
	private final Point mapPoint;

	public Marker(final Bitmap icon, final GeoPoint position) {
		super(icon);
		this.icon = icon;
		this.position = position;
		this.mapPoint = new Point();
	}

	public Marker(final Bitmap icon) {
		this(icon, null);
	}

	@Override
	public void draw(final Canvas c, final MapView view, final boolean shadow) {
		super.draw(c, view, shadow);

		view.getProjection().toPixels(this.position == null ? view.getMapCenter() : position, mapPoint);

		c.drawBitmap(icon,
				mapPoint.x - icon.getWidth() / 2,
				mapPoint.y - icon.getHeight(),
				null);

	}
}