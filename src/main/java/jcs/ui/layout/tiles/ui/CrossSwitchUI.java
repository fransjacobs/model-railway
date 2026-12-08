/*
 * Copyright 2025 Frans Jacobs.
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
package jcs.ui.layout.tiles.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.geom.Path2D;
import java.awt.geom.Ellipse2D;
import javax.swing.JComponent;
import javax.swing.plaf.ComponentUI;
import jcs.commandStation.events.AccessoryEvent;
import jcs.entities.AccessoryBean;
import jcs.entities.TileBean;
import jcs.entities.TileBean.Direction;
import jcs.ui.layout.tiles.Tile;
import jcs.ui.layout.tiles.TileCache;
import jcs.ui.layout.tiles.TileModel;
import jcs.ui.util.LayoutColorPalette;

public class CrossSwitchUI extends TileUI implements MouseListener, MouseMotionListener {

  private static final int TRACK_BAND_WIDTH = 60;
  private static final int DIAGONAL_BAND_WIDTH = (int) Math.round(TRACK_BAND_WIDTH * Math.sqrt(2.0));
  private static final int RED_INLAY_WIDTH = 24;

  public CrossSwitchUI() {

  }

  public static ComponentUI createUI(JComponent c) {
    return new CrossSwitchUI();
  }

  @Override
  public void installUI(JComponent c) {
    Tile tile = (Tile) c;
    tile.addMouseListener(this);
    tile.addMouseMotionListener(this);
  }

  @Override
  public void uninstallUI(JComponent c) {
    Tile tile = (Tile) c;
    tile.removeMouseListener(this);
    tile.removeMouseMotionListener(this);
  }

  protected void renderStraight(Graphics2D g2, Color color) {
    int xx = 0;
    int yy = 170;
    int w = RENDER_WIDTH;
    int h = 60;

    g2.setStroke(new BasicStroke(4, BasicStroke.JOIN_MITER, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillRect(xx, yy, w, h);
  }

  protected void renderRouteStraight(Graphics2D g2, Color color) {
    int xx = 0;
    int yy = 190;
    int w = RENDER_WIDTH;
    int h = 20;

    g2.setStroke(new BasicStroke(4, BasicStroke.JOIN_MITER, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillRect(xx, yy, w, h);
  }

  protected void renderStraight2(Graphics2D g2, Color color) {
    int xx = RENDER_WIDTH;
    int yy = 170;
    int w = RENDER_WIDTH;
    int h = 60;

    g2.setStroke(new BasicStroke(4, BasicStroke.JOIN_MITER, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillRect(xx, yy, w, h);
  }

  protected void renderRouteStraight2(Graphics2D g2, Color color) {
    int xx = RENDER_WIDTH;
    int yy = 190;
    int w = RENDER_WIDTH;
    int h = 20;

    g2.setStroke(new BasicStroke(4, BasicStroke.JOIN_MITER, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillRect(xx, yy, w, h);
  }

  protected void renderDiagonal(Graphics2D g2, Color color, JComponent c) {
    renderDiagonal(g2, color, c, DIAGONAL_BAND_WIDTH);
  }

  private void renderDiagonal(Graphics2D g2, Color color, JComponent c, int bandWidth) {
    Tile tile = (Tile) c;
    TileBean.Direction direction = tile.getDirection();

    int[] xPoints, yPoints;
    int halfWidth = bandWidth / 2;
    if (TileBean.Direction.RIGHT.equals(direction)) {
      // North-to-east diagonal band.
      xPoints = new int[]{200 - halfWidth, 200 + halfWidth, 360 + halfWidth, 360 - halfWidth};
      yPoints = new int[]{0, 0, 160, 160};
    } else {
      // North-to-west diagonal band.
      xPoints = new int[]{600 - halfWidth, 600 + halfWidth, 440 + halfWidth, 440 - halfWidth};
      yPoints = new int[]{0, 0, 160, 160};
    }

    g2.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillPolygon(xPoints, yPoints, xPoints.length);
  }

  protected void renderRouteDiagonal(Graphics2D g2, Color color, JComponent c) {
    Tile tile = (Tile) c;
    TileBean.Direction direction = tile.getDirection();

    int[] xPoints, yPoints;
    if (TileBean.Direction.RIGHT.equals(direction)) {
      // \\
      //  \
      xPoints = new int[]{190, 210, 370, 350};
      yPoints = new int[]{0, 0, 160, 160};
    } else {
      //  //
      //  /
      xPoints = new int[]{590, 610, 450, 430};
      yPoints = new int[]{0, 0, 160, 160};
    }

    g2.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillPolygon(xPoints, yPoints, xPoints.length);
  }

  protected void renderDiagonal2(Graphics2D g2, Color color, JComponent c) {
    renderDiagonal2(g2, color, c, DIAGONAL_BAND_WIDTH);
  }

  private void renderDiagonal2(Graphics2D g2, Color color, JComponent c, int bandWidth) {
    Tile tile = (Tile) c;
    TileBean.Direction direction = tile.getDirection();

    int[] xPoints, yPoints;
    int halfWidth = bandWidth / 2;
    if (TileBean.Direction.RIGHT.equals(direction)) {
      // West-to-south diagonal band.
      xPoints = new int[]{430 - halfWidth, 430 + halfWidth, 600 + halfWidth, 600 - halfWidth};
      yPoints = new int[]{240, 240, 400, 400};
    } else {
      // East-to-south diagonal band.
      xPoints = new int[]{370 + halfWidth, 370 - halfWidth, 200 - halfWidth, 200 + halfWidth};
      yPoints = new int[]{240, 240, 400, 400};
    }

    g2.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillPolygon(xPoints, yPoints, xPoints.length);
  }

  private void renderRedInlays(Graphics2D g2, JComponent c, Color redColor) {
    boolean right = Direction.RIGHT == ((Tile) c).getDirection();
    Path2D upperRoute = new Path2D.Double();
    Path2D lowerRoute = new Path2D.Double();

    if (right) {
      // North-to-east and west-to-south. Their horizontal inlays sit on
      // opposite edges of the gray track bed.
      upperRoute.moveTo(200, 0);
      upperRoute.lineTo(360, 160);
      upperRoute.lineTo(400, 184);
      upperRoute.lineTo(800, 184);

      lowerRoute.moveTo(0, 216);
      lowerRoute.lineTo(400, 216);
      lowerRoute.lineTo(430, 240);
      lowerRoute.lineTo(600, 400);
    } else {
      // Mirrored north-to-west and east-to-south paths.
      upperRoute.moveTo(600, 0);
      upperRoute.lineTo(440, 160);
      upperRoute.lineTo(400, 184);
      upperRoute.lineTo(0, 184);

      lowerRoute.moveTo(800, 216);
      lowerRoute.lineTo(400, 216);
      lowerRoute.lineTo(370, 240);
      lowerRoute.lineTo(200, 400);
    }

    g2.setPaint(redColor);
    g2.setStroke(new BasicStroke(RED_INLAY_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.draw(upperRoute);
    g2.draw(lowerRoute);
  }

  protected void renderRouteDiagonal2(Graphics2D g2, Color color, JComponent c) {
    Tile tile = (Tile) c;
    TileBean.Direction direction = tile.getDirection();

    int[] xPoints, yPoints;
    if (TileBean.Direction.RIGHT.equals(direction)) {
      //  \
      //  \\
      xPoints = new int[]{420, 440, 610, 590};
      yPoints = new int[]{240, 240, 400, 400};
    } else {
      //   /
      //  //
      xPoints = new int[]{380, 360, 190, 210};
      yPoints = new int[]{240, 240, 400, 400};
    }

    g2.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g2.setPaint(color);
    g2.fillPolygon(xPoints, yPoints, xPoints.length);
  }

  @Override
  public void renderTile(Graphics2D g2, JComponent c) {
    Tile tile = (Tile) c;
    TileModel model = tile.getModel();
    AccessoryBean.AccessoryValue accessoryValue = model.getAccessoryValue();

    if (accessoryValue == null) {
      accessoryValue = AccessoryBean.AccessoryValue.OFF;
    }

    LayoutColorPalette.Colors colors = LayoutColorPalette.getInstance().getColors();
    switch (accessoryValue) {
      case RED -> {
        // Keep the full track bed gray and draw the selected routes as a
        // narrower red inlay. The geometry shows the connections without
        // relying on different shades of red.
        renderStraight(g2, trackColor);
        renderStraight2(g2, trackColor);
        renderDiagonal(g2, trackColor, c);
        renderDiagonal2(g2, trackColor, c);

        renderRedInlays(g2, c, colors.turnoutRedColor());
      }
      case GREEN -> {
        // The diagonal polygons use a wider horizontal span to give them the
        // same perpendicular thickness as the horizontal track bands.
        renderDiagonal(g2, colors.turnoutGreenColor(), c);
        renderDiagonal2(g2, colors.turnoutGreenColor(), c);

        renderStraight(g2, colors.turnoutGreenColor());
        renderStraight2(g2, colors.turnoutGreenColor());
      }
      default -> {
        renderStraight(g2, trackColor);
        renderStraight2(g2, trackColor);

        renderDiagonal(g2, trackColor, c);
        renderDiagonal2(g2, trackColor, c);
      }
    }
  }

  @Override
  public void renderTileRoute(Graphics2D g2, JComponent c) {
    Tile tile = (Tile) c;
    TileModel model = tile.getModel();
    TileBean.Direction direction = tile.getDirection();
    TileBean.Orientation orientation = tile.getOrientation();

    if (model.getIncomingSide() == null) {
      model.setIncomingSide(model.getTileOrienation());
    }
    TileBean.Orientation incomingSide = model.getIncomingSide();

    AccessoryBean.AccessoryValue routeValue = tile.getRouteValue();
    if (routeValue == null) {
      routeValue = AccessoryBean.AccessoryValue.OFF;
    }

    if (tile.isHorizontal()) {
      if (AccessoryBean.AccessoryValue.GREEN == routeValue && (TileBean.Orientation.NORTH == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
        renderRouteDiagonal(g2, trackRouteColor, c);
        renderRouteDiagonal2(g2, trackRouteColor, c);
      } else if (AccessoryBean.AccessoryValue.GREEN == routeValue && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.WEST == incomingSide)) {
        renderRouteStraight(g2, trackRouteColor);
        renderRouteStraight2(g2, trackRouteColor);
      } else if (AccessoryBean.AccessoryValue.RED == routeValue && TileBean.Orientation.EAST == orientation) {
        if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteStraight2(g2, trackRouteColor);
          renderRouteDiagonal(g2, trackRouteColor, c);
        } else if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteDiagonal2(g2, trackRouteColor, c);
          renderRouteStraight(g2, trackRouteColor);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteStraight2(g2, trackRouteColor);
          renderRouteDiagonal2(g2, trackRouteColor, c);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteStraight(g2, trackRouteColor);
          renderRouteDiagonal(g2, trackRouteColor, c);
        }
      } else if (AccessoryBean.AccessoryValue.RED == routeValue && TileBean.Orientation.WEST == orientation) {
        if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteStraight(g2, trackRouteColor);
          renderRouteDiagonal2(g2, trackRouteColor, c);
        } else if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteDiagonal(g2, trackRouteColor, c);
          renderRouteStraight2(g2, trackRouteColor);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteStraight(g2, trackRouteColor);
          renderRouteDiagonal(g2, trackRouteColor, c);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteStraight2(g2, trackRouteColor);
          renderRouteDiagonal2(g2, trackRouteColor, c);
        }
      }
    } else {
      if (AccessoryBean.AccessoryValue.GREEN == routeValue && (TileBean.Orientation.NORTH == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
        renderRouteStraight(g2, trackRouteColor);
        renderRouteStraight2(g2, trackRouteColor);
      } else if (AccessoryBean.AccessoryValue.GREEN == routeValue && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.WEST == incomingSide)) {
        renderRouteDiagonal(g2, trackRouteColor, c);
        renderRouteDiagonal2(g2, trackRouteColor, c);
      } else if (AccessoryBean.AccessoryValue.RED == routeValue && TileBean.Orientation.SOUTH == orientation) {
        if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteStraight2(g2, trackRouteColor);
          renderRouteDiagonal(g2, trackRouteColor, c);
        } else if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteDiagonal2(g2, trackRouteColor, c);
          renderRouteStraight(g2, trackRouteColor);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteStraight(g2, trackRouteColor);
          renderRouteDiagonal(g2, trackRouteColor, c);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteStraight2(g2, trackRouteColor);
          renderRouteDiagonal2(g2, trackRouteColor, c);
        }
      } else if (AccessoryBean.AccessoryValue.RED == routeValue && TileBean.Orientation.NORTH == orientation) {
        if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteStraight(g2, trackRouteColor);
          renderRouteDiagonal2(g2, trackRouteColor, c);
        } else if (TileBean.Direction.RIGHT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteDiagonal(g2, trackRouteColor, c);
          renderRouteStraight2(g2, trackRouteColor);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.EAST == incomingSide || TileBean.Orientation.NORTH == incomingSide)) {
          renderRouteStraight2(g2, trackRouteColor);
          renderRouteDiagonal2(g2, trackRouteColor, c);
        } else if (TileBean.Direction.LEFT == direction && (TileBean.Orientation.WEST == incomingSide || TileBean.Orientation.SOUTH == incomingSide)) {
          renderRouteStraight(g2, trackRouteColor);
          renderRouteDiagonal(g2, trackRouteColor, c);
        }
      }
    }
  }

//  @Override
//  protected void drawCenterPoint(Graphics2D g2d, Color color, double size, JComponent c) {
//    Tile tile = (Tile) c;
//    TileModel model = tile.getModel();
//    TileBean.Orientation tileOrientation = model.getTileOrienation();
//
//    //A CrossSwitch has 1 alternate point
//    //1st square holds the centerpoint
//    //2nd square 
//    double dX1, dX2, dY1, dY2;
//    switch (tileOrientation) {
//      case SOUTH -> {
//        dX1 = renderWidth / 2 - size / 2;
//        dY1 = renderHeight / 2 - renderHeight / 4 - size / 2;
//        dX2 = renderWidth / 2 + renderWidth - size / 4;
//        dY2 = renderHeight / 2 - renderHeight / 4 - size / 4;
//      }
//      case WEST -> {
//        dX1 = renderWidth / 2 - renderWidth / 4 - size / 2;
//        dY1 = renderHeight / 2 - size / 2;
//        dX2 = renderWidth / 2 + renderWidth / 4 - size / 4;
//        dY2 = renderHeight / 2 - size / 4;
//      }
//      case NORTH -> {
//        dX1 = renderWidth / 2 - size / 2;
//        dY1 = renderHeight / 2 - renderHeight / 4 - size / 2;
//        dX2 = renderWidth / 2 + renderWidth - size / 4;
//        dY2 = renderHeight / 2 - renderHeight / 4 - size / 4;
//      }
//      default -> {
//        //East
//        dX1 = renderWidth / 2 - renderWidth / 4 - size / 2;
//        dY1 = renderHeight / 2 - size / 2;
//        dX2 = renderWidth / 2 + renderWidth / 4 - size / 4;
//        dY2 = renderHeight / 2 - size / 4;
//      }
//    }
//
//    g2d.setColor(color);
//    g2d.fill(new Ellipse2D.Double(dX1, dY1, size, size));
//    g2d.fill(new Ellipse2D.Double(dX2, dY2, size / 2, size / 2));
//  }
  @Override
  protected void drawCenterPoint(Graphics2D g2d, Color color, double size, JComponent c) {
    // For a standard tile renderWidth == renderHeight == RENDER_GRID*2, so
    // renderWidth/2 == RENDER_GRID. For CrossSwitch renderWidth == RENDER_GRID*4,
    // so the default would draw at 2*RENDER_GRID — wrong.
    // The anchor (tileX,tileY) always maps to (RENDER_GRID, RENDER_GRID) in
    // the canonical EAST render space. The rotation transform handles the rest.
    double dX = RENDER_GRID - size / 2;
    double dY = RENDER_GRID - size / 2;

    g2d.setColor(color);
    g2d.fill(new Ellipse2D.Double(dX, dY, size, size));
  }

  @Override
  public void mousePressed(MouseEvent e) {
    //Only JCS is in CONTROL mode (readonly) activate accessory action events. 
    if (isControlMode((Component) e.getSource()) && e.getButton() == MouseEvent.BUTTON1) {
      Tile tile = (Tile) e.getSource();
      tile.setActive(!tile.isActive());

      if (tile.getAccessoryBean() != null) {
        AccessoryBean ab = tile.getAccessoryBean();
        ab.toggle();
        tile.setAccessoryValue(ab.getAccessoryValue());

        AccessoryEvent aae = new AccessoryEvent(ab);
        TileCache.enqueTileAction(aae);
        //Logger.trace("Changing Tile " + tile.getId() + " Accessory " + ab.getId() + " to " + ab.getAccessoryValue().getValue() + "...");
      }
    } else {
      redispatchToParent(e);
    }
  }

  @Override
  public void mouseReleased(MouseEvent e) {
    redispatchToParent(e);
  }

  @Override
  public void mouseClicked(MouseEvent e) {
    redispatchToParent(e);
  }

  @Override
  public void mouseEntered(MouseEvent e) {
    Tile tile = (Tile) e.getSource();
    String toolTipText = tile.getId();
    if (tile.getAccessoryBean() != null) {
      toolTipText = toolTipText + "; Id: " + tile.getAccessoryBean().getId();
    }
    tile.setToolTipText(toolTipText);
    redispatchToParent(e);
  }

  @Override
  public void mouseExited(MouseEvent e) {
    //Logger.trace("Mouse button " + e.getButton() + " @ (" + e.getXOnScreen() + ",");
    Tile tile = (Tile) e.getSource();
    tile.setToolTipText(null);
    redispatchToParent(e);
  }

  @Override
  public void mouseDragged(MouseEvent e) {
    //Logger.trace("Mouse button " + e.getButton() + " @ (" + e.getXOnScreen() + "," + e.getYOnScreen());
    redispatchToParent(e);
  }

  @Override
  public void mouseMoved(MouseEvent e) {
    //Logger.trace("Mouse button " + e.getButton() + " @ (" + e.getXOnScreen() + "," + e.getYOnScreen());
    redispatchToParent(e);
  }
}
