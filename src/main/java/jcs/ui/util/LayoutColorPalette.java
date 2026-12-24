/*
 * Copyright 2026 Frans Jacobs.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package jcs.ui.util;

import java.awt.Color;
import java.util.Objects;
import org.tinylog.Logger;

/**
 * Holds the effective colors used to draw the layout.
 *
 * <p>
 * Colors are published as one immutable snapshot.</p>
 */
public final class LayoutColorPalette {

  public static final String TRACK_COLOR = "layout.track.color";
  public static final String ROUTE_COLOR = "layout.route.color";
  public static final String TURNOUT_RED_COLOR = "layout.turnout.red";
  public static final String TURNOUT_GREEN_COLOR = "layout.turnout.green";
  public static final String SENSOR_FREE_COLOR = "layout.sensor.free";
  public static final String SENSOR_OCCUPIED_COLOR = "layout.sensor.occupied";

  private volatile Colors colors = Colors.defaults();

  private LayoutColorPalette() {
  }

  public static LayoutColorPalette getInstance() {
    return Holder.INSTANCE;
  }

  private static class Holder {

    private static final LayoutColorPalette INSTANCE = new LayoutColorPalette();
  }

  /**
   * Load saved values from the system properties populated by the persistence service during startup.<br>
   * Missing or invalid values use the defaults.
   */
  public void reloadFromSystemProperties() {
    colors = new Colors(
            readColor(TRACK_COLOR, Color.lightGray),
            readColor(ROUTE_COLOR, Color.darkGray),
            readColor(TURNOUT_RED_COLOR, Color.red),
            readColor(TURNOUT_GREEN_COLOR, Color.green),
            readColor(SENSOR_FREE_COLOR, Color.green),
            readColor(SENSOR_OCCUPIED_COLOR, Color.red)
    );
    Logger.trace("Layout colors loaded: {}", colorsToString(colors));
  }

  private Color readColor(String key, Color defaultColor) {
    String value = System.getProperty(key);
    if (value == null || value.isBlank()) {
      return defaultColor;
    }

    try {
      return Color.decode(value.trim());
    } catch (NumberFormatException ex) {
      Logger.warn("Invalid color value for property {}; using default", key);
      return defaultColor;
    }
  }

  public Colors getColors() {
    return colors;
  }

  public Color getTrackColor() {
    return colors.trackColor();
  }

  public Color getRouteColor() {
    return colors.routeColor();
  }

  public Color getTurnoutRedColor() {
    return colors.turnoutRedColor();
  }

  public Color getTurnoutGreenColor() {
    return colors.turnoutGreenColor();
  }

  public Color getSensorFreeColor() {
    return colors.sensorFreeColor();
  }

  public Color getSensorOccupiedColor() {
    return colors.sensorOccupiedColor();
  }

  public void setNewColors(Colors newColors) {
    colors = Objects.requireNonNull(newColors, "newColors");
    Logger.trace("Layout colors updated: {}", colorsToString(newColors));
  }

  private String colorsToString(Colors colors) {
    return "Track=" + toHex(colors.trackColor())
            + ", Route=" + toHex(colors.routeColor())
            + ", TurnoutRed=" + toHex(colors.turnoutRedColor())
            + ", TurnoutGreen=" + toHex(colors.turnoutGreenColor())
            + ", SensorFree=" + toHex(colors.sensorFreeColor())
            + ", SensorOccupied=" + toHex(colors.sensorOccupiedColor());
  }

  public static String toHex(Color color) {
    Objects.requireNonNull(color, "color");
    return String.format("#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
  }

  /**
   * Immutable set of layout colors.
   */
  public record Colors(Color trackColor, Color routeColor, Color turnoutRedColor, Color turnoutGreenColor, Color sensorFreeColor, Color sensorOccupiedColor) {

    public Colors {
      Objects.requireNonNull(trackColor, "trackColor");
      Objects.requireNonNull(routeColor, "routeColor");
      Objects.requireNonNull(turnoutRedColor, "turnoutRedColor");
      Objects.requireNonNull(turnoutGreenColor, "turnoutGreenColor");
      Objects.requireNonNull(sensorFreeColor, "sensorFreeColor");
      Objects.requireNonNull(sensorOccupiedColor, "sensorOccupiedColor");
    }

    public static Colors defaults() {
      return new Colors(Color.lightGray, Color.darkGray, Color.red, Color.green, Color.green, Color.red);
    }
  }

}
