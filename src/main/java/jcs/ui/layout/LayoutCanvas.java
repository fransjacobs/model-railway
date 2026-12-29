/*
 * Copyright 2023 Frans Jacobs.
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
package jcs.ui.layout;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.TransferHandler.TransferSupport;
import jcs.commandStation.automation.Dispatcher;
import jcs.commandStation.automation.RailController;
import jcs.entities.BlockBean;
import jcs.entities.BlockBean.BlockState;
import jcs.entities.LocomotiveBean;
import jcs.entities.RouteBean;
import jcs.entities.TileBean;
import jcs.entities.TileBean.Direction;
import jcs.entities.TileBean.Orientation;
import static jcs.entities.TileBean.Orientation.SOUTH;
import jcs.entities.TileBean.TileType;
import static jcs.entities.TileBean.TileType.BLOCK;
import static jcs.entities.TileBean.TileType.CURVED;
import static jcs.entities.TileBean.TileType.END;
import static jcs.entities.TileBean.TileType.SENSOR;
import static jcs.entities.TileBean.TileType.SIGNAL;
import static jcs.entities.TileBean.TileType.STRAIGHT;
import static jcs.entities.TileBean.TileType.STRAIGHT_DIR;
import static jcs.entities.TileBean.TileType.SWITCH;
import jcs.persistence.PersistenceFactory;
import jcs.ui.layout.dialogs.BlockControlDialog;
import jcs.ui.layout.dialogs.BlockDialog;
import jcs.ui.layout.dialogs.SensorDialog;
import jcs.ui.layout.dialogs.SignalDialog;
import jcs.ui.layout.dialogs.SwitchDialog;
import jcs.ui.layout.pathfinding.astar.AStar;
import jcs.ui.layout.tiles.Block;
import jcs.ui.layout.tiles.Sensor;
import jcs.ui.layout.tiles.Signal;
import jcs.ui.layout.tiles.Switch;
import jcs.ui.layout.tiles.Tile;
import jcs.ui.layout.tiles.TileCache;
import org.tinylog.Logger;
import static jcs.entities.TileBean.TileType.CROSS_SWITCH;
import jcs.ui.layout.tiles.LayoutScale;

/**
 * This canvas / Panel is used to draw the layout
 *
 */
public class LayoutCanvas extends JPanel {

  private static final long serialVersionUID = 9075914241802892566L;

  private enum Mode {
    EDIT,
    CONTROL
  }

  static final int LINE_GRID = 1;

  private int gridType = LINE_GRID;

  private volatile boolean readonly;
  private Mode mode;

  private Orientation orientation;
  private Direction direction;
  private TileType tileType;

  private Point mouseLocation = new Point();

  private final ExecutorService executor;
  private boolean routingLayout;

  private Tile selectedTile;

  private RoutesDialog routesDialog;

  private boolean showCenter;

  private volatile boolean loading;
  private boolean initialLoadRequested = false;

  private static final BasicStroke GRID_STROKE = new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

  public LayoutCanvas() {
    this(false);
  }

  public LayoutCanvas(boolean readonly) {
    super();
    setLayout(null);
    setOpaque(true);

    showCenter = "true".equalsIgnoreCase(System.getProperty("tile.show.center", "false"));

    this.readonly = readonly;
    executor = Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "layout-canvas-worker");
      t.setDaemon(true);
      return t;
    });

    if (readonly) {
      mode = Mode.CONTROL;
    } else {
      mode = Mode.EDIT;
    }

    orientation = Orientation.EAST;
    direction = Direction.CENTER;

    initComponents();
    postInit();
  }

  private void postInit() {
    routesDialog = new RoutesDialog(getParentFrame(), false, this, readonly);

    if (!readonly) {
      setTransferHandler(new TileBeanDropHandler());
    }
  }

  public boolean isReadonly() {
    return readonly;
  }

  public void setReadonly(boolean readonly) {

    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(() -> setReadonly(readonly));
      return;
    }

    boolean modeChanged = this.readonly != readonly;

    // Remove any editor selection before changing modes.
    // Previously this happened indirectly during reload.
    if (modeChanged) {
      resetSelection();
    }

    this.readonly = readonly;
    this.mode = readonly ? Mode.CONTROL : Mode.EDIT;

    // Enable drag-and-drop only in edit mode.
    if (readonly) {
      setTransferHandler(null);
    } else if (getTransferHandler() == null) {
      setTransferHandler(new TileBeanDropHandler());
    }

    if (routesDialog != null) {
      routesDialog.setReadonly(readonly);
    }

    // Load the layout only once during initial setup.
    // Do not reload just because the operating mode changes.
    if (!initialLoadRequested) {
      initialLoadRequested = true;
      loadLayoutInBackground();
    }

    if (modeChanged) {
      repaint();
    }
  }

  /**
   * Paint the grid a last
   *
   * @param g
   */
  @Override
  public void paint(Graphics g) {
    //long started = System.currentTimeMillis();
    super.paint(g);

    switch (gridType) {
      case 1 ->
        paintLineGrid(g);
      case 2 ->
        paintDotGrid(g);
      //default -> no grid
      }

    //long now = System.currentTimeMillis();
    //Logger.trace("Duration: {} ms.", (now - started));
  }

  @Override
  public Component add(Component component) {
    super.add(component);
    if (component instanceof Tile tile) {
      tile.setBounds(tile.getTileBounds());
    }
    return component;
  }

  @Override
  public Component add(String name, Component component) {
    if (component instanceof Tile tile) {
      super.add(tile.getId(), tile);
      tile.setBounds(tile.getTileBounds());
    } else {
      super.add(component);
    }
    return component;
  }

//  private void paintLineGridOld(Graphics g) {
//    int width = getWidth();
//    int height = getHeight();
//
//    Graphics2D gc = (Graphics2D) g;
//    //Paint p = gc.getPaint();
//    gc.setPaint(Color.lightGray);
//    gc.setStroke(GRID_STROKE);
//
//    int grid = LayoutScale.getInstance().scaledGrid() * 2;
//
//    for (int x = 0; x < width; x += grid) {
//      gc.drawLine(x, 0, x, height);
//    }
//
//    for (int y = 0; y < height; y += grid) {
//      gc.drawLine(0, y, width, y);
//    }
//  }
  private void paintLineGrid(Graphics g) {
    Rectangle clip = g.getClipBounds();

    if (clip == null) {
      clip = new Rectangle(0, 0, getWidth(), getHeight());
    }

    int grid = LayoutScale.getInstance().scaledGrid() * 2;

    if (grid <= 0) {
      return;
    }

    // Limit painting to the canvas itself
    Rectangle visible = clip.intersection(
            new Rectangle(0, 0, getWidth(), getHeight())
    );

    if (visible.isEmpty()) {
      return;
    }

    Graphics2D gc = (Graphics2D) g.create();

    try {
      gc.setPaint(Color.lightGray);
      gc.setStroke(GRID_STROKE);

      // Start at the nearest grid line before the visible area
      int startX = (visible.x / grid) * grid;
      int startY = (visible.y / grid) * grid;

      int endX = visible.x + visible.width;
      int endY = visible.y + visible.height;

      // Vertical grid lines
      for (int x = startX; x < endX; x += grid) {
        gc.drawLine(x, visible.y, x, endY);
      }

      // Horizontal grid lines
      for (int y = startY; y < endY; y += grid) {
        gc.drawLine(visible.x, y, endX, y);
      }
    } finally {
      gc.dispose();
    }
  }

  private void paintDotGrid(Graphics g) {
    Rectangle clip = g.getClipBounds();

    if (clip == null) {
      clip = new Rectangle(0, 0, getWidth(), getHeight());
    }

    int step = LayoutScale.getInstance().scaledTileSize();

    if (step <= 0) {
      return;
    }

    Rectangle visible = clip.intersection(
            new Rectangle(0, 0, getWidth(), getHeight())
    );

    if (visible.isEmpty()) {
      return;
    }

    Graphics2D gc = (Graphics2D) g.create();

    try {
      // Include dots that partially overlap the visible area
      int startX = (Math.max(0, visible.x - 2) / step) * step;
      int startY = (Math.max(0, visible.y - 2) / step) * step;

      int endX = visible.x + visible.width + 2;
      int endY = visible.y + visible.height + 2;

      for (int x = startX; x < endX; x += step) {
        for (int y = startY; y < endY; y += step) {
          gc.fillOval(x - 2, y - 2, 4, 4);
        }
      }
    } finally {
      gc.dispose();
    }
  }

  void setGridType(int gridType) {
    this.gridType = gridType;
    this.repaint();
  }

  void resetSelection() {
    if (this.selectedTile != null) {
      this.selectedTile.setSelected(false);
      this.selectedTile.markImageDirty();
      this.selectedTile = null;
    }
    this.tileType = TileType.NONE;
  }

  void setTileType(TileBean.TileType tileType) {
    this.tileType = tileType;
    Logger.trace("TileType: " + tileType + " Current mode: " + mode);
  }

  public void setScale(int scalePercent) {
    // All Swing component changes must happen on the EDT.
    if (!SwingUtilities.isEventDispatchThread()) {
      SwingUtilities.invokeLater(() -> setScale(scalePercent));
      return;
    }

    long started = System.currentTimeMillis();

    // Clear selection before changing the scale.
    if (selectedTile != null) {
      selectedTile.setSelected(false);
      selectedTile = null;
    }

    LayoutScale scale = LayoutScale.getInstance();
    scale.setScalePercent(scalePercent);

    // Update every tile's dimensions and position.
    for (Component c : getComponents()) {
      if (c instanceof Tile tile) {
        // Keep the existing scaled-image mode.
        tile.setScaleImage(true);

        // A new zoom percentage requires a new cached image,
        // even if isScaleImage() was already true.
        tile.markImageDirty();
        // Recalculate bounds using the new scale.
        tile.setBounds(tile.getTileBounds());
      }
    }

    // Resize the canvas to the new zoom level.
    Dimension canonical = TileCache.getMinCanvasSize();

    setPreferredSize(new Dimension(
            scale.toDisplay(canonical.width),
            scale.toDisplay(canonical.height)
    ));

    revalidate();
    repaint();

    Logger.debug("Updated layout scale to {}% for {} tiles in {} ms", scalePercent, getComponentCount(), System.currentTimeMillis() - started);
  }

//  @SuppressWarnings("unused")
//  void setDirection(Direction direction) {
//    this.direction = direction;
//  }
  void loadLayoutInBackground() {
    if (!loading) {
      executor.execute(() -> {
        try {
          loading = true;
          List<Tile> tiles = TileCache.loadTiles(readonly);

          java.awt.EventQueue.invokeLater(() -> {
            long now = System.currentTimeMillis();

            loadTiles(tiles);

            revalidate();
            repaint();
            long duration = System.currentTimeMillis() - now;
            Logger.trace("Loading {} tiles finished in {} ms...", tiles.size(), duration);
          });
        } finally {
          loading = false;
        }
      });
    }
  }

  private void loadTiles(List<Tile> tiles) {
    removeAll();
    selectedTile = null;

    Dimension minSize = TileCache.getMinCanvasSize();
    setPreferredSize(minSize);

    long now = System.currentTimeMillis();

    for (Tile tile : tiles) {
      add(tile);
      if (showCenter) {
        tile.setDrawCenterPoint(showCenter);
      }
    }

    long duration = System.currentTimeMillis() - now;
    Logger.trace("Added {} tiles in {} ms...", tiles.size(), duration);
  }

  private void mouseMoveAction(@SuppressWarnings("unused") MouseEvent evt) {
    if (selectedTile != null) {
      setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
    } else {
      setCursor(Cursor.getDefaultCursor());
    }
  }

  private void mousePressedAction(MouseEvent evt) {
    Logger.trace("@ (" + evt.getX() + "," + evt.getY() + ")");
    Point snapPoint = LayoutUtil.snapToGrid(evt.getPoint());
    //Clear any previous selection
    Tile previousSelected = selectedTile;

    selectedTile = TileCache.findTile(snapPoint);
    //Only show selected tile in edit mode
    if (selectedTile != null && Mode.CONTROL != mode) {
      selectedTile.setSelected(true);
      repaint(selectedTile.getTileBounds());
    }

    if (previousSelected != null && selectedTile != null && previousSelected.getId().equals(selectedTile.getId())) {
      Logger.trace("Same tile " + selectedTile.getId() + " selected");
    } else if (previousSelected != null) {
      previousSelected.setSelected(false);
      //epaint(previousSelected.getTileBounds());
    }

    switch (mode) {
      case CONTROL -> {
        if (selectedTile != null) {
          if (evt.getButton() == MouseEvent.BUTTON1) {
            executeControlActionForTile(selectedTile);
          } else {
            if (selectedTile.isBlock()) {
              showBlockPopupMenu(selectedTile, snapPoint);
            }
          }
        }
      }
      case EDIT -> {
        if (MouseEvent.BUTTON1 == evt.getButton() && selectedTile == null) {
          //Only add a new tile when there is no tile on the selected snapPoint
          Logger.trace("Adding a new tile: {} @ ({}, {})", tileType, snapPoint.x, snapPoint.y);
          selectedTile = addTile(snapPoint, tileType, orientation, direction, true, showCenter);
          if (selectedTile != null) {
            repaint(selectedTile.getTileBounds());
          }
        } else {
          if (selectedTile != null) {
            Logger.trace("A tile exists: {} @ ({}, {}) id: {}", selectedTile.getTileType(), snapPoint.x, snapPoint.y, selectedTile.getId());
          } else {
            // In Add mode position is free show the menu option to place a Track Component
            //remember the mouse location
            mouseLocation = new Point(evt.getX(), evt.getY());
            addPopupMenu.show(this, evt.getX(), evt.getY());
            //Logger.warn("Found nothing (" + snapPoint.x + ", " + snapPoint.y + ")");
          }
        }
        if (MouseEvent.BUTTON3 == evt.getButton() && selectedTile != null) {
          showOperationsPopupMenu(selectedTile, snapPoint);
        }
      }
      default -> {
        Logger.trace((selectedTile != null ? "Selected tile: " + selectedTile.getId() + ", " + selectedTile.xyToString() : "No tile @ (" + snapPoint.x + "," + snapPoint.y + ")"));
        if (MouseEvent.BUTTON3 == evt.getButton()) {
          showOperationsPopupMenu(selectedTile, snapPoint);
        }
      }
    }
  }

  Tile addTile(TileType tileType, Direction direction) {
    Point addPoint = LayoutUtil.snapToGrid(mouseLocation);
    return addTile(addPoint, tileType, getOrientation(), direction, true, showCenter);
  }

  Tile addTile(Point p, TileType tileType, Orientation orientation, Direction direction, boolean selected, boolean showCenter) {
    Logger.trace("Adding: {} @ {} O: {} D: {}", tileType, p, orientation, direction);
    if (TileType.NONE == tileType) {
      return null;
    }

    Tile tile = TileCache.createTile(tileType, orientation, direction, p);

    //Set the "last" used properties
    this.tileType = tileType;
    this.orientation = orientation;
    this.direction = direction;

    if (TileCache.canMoveTo(tile, p)) {
      tile.setSelected(selected);
      tile.setDrawCenterPoint(showCenter);
      add(tile);
      tile.setScaleImage(true);
      tile.setBounds(tile.getTileBounds());
      TileCache.addAndSaveTile(tile);

      //unselect the previous selected tile if applicable 
      if (selectedTile != null) {
        selectedTile.setSelected(false);
        repaint(selectedTile.getTileBounds());
      }
      selectedTile = tile;
      repaint(selectedTile.getTileBounds());

      return tile;
    } else {
      Tile occ = TileCache.findTile(p);
      if (occ != null) {
        Logger.trace("Can't add tile {} on {} Is occupied by {}", tile.getId(), tile.xyToString(), occ.getId());
        TileCache.rollback(tile);
      }
      return null;
    }
  }

  public void persistTile(Tile tile) {
    TileCache.persistTile(tile);
  }

  public void persistBlock(BlockBean blockBean) {
    TileCache.persistBlock(blockBean);
  }

  public boolean isSupported(List flavors) {
    return true;
  }

  public void paintDropTarget(DropTargetEvent e, int action) {
    Logger.trace(e.toString() + " action: " + action);
  }

  public boolean canDrop(DropTargetDropEvent e, int action) {
    Logger.trace(e.toString() + " action: " + action);

    return true;
  }

  public void drop(DropTargetDropEvent e, int action) {
    Logger.trace(e.toString() + " action: " + action);

  }

  Orientation getOrientation() {
    return orientation;
  }

  @SuppressWarnings("unused")
  Direction getDirection() {
    return direction;
  }

  void deleteSelectedTile() {
    if (selectedTile != null) {
      Logger.trace("Selected Tile " + selectedTile.getId());
      removeTile(selectedTile);
    }
  }

  void removeTile(Tile tile) {
    if (readonly || tile.getParent() != this) {
      return;
    }
    if (routingLayout) {
      // The route generator is still using the layout snapshot that includes this tile.
      executor.execute(() -> SwingUtilities.invokeLater(() -> removeTile(tile)));
      return;
    }
    try {
      if (!TileCache.deleteTile(tile)) {
        return;
      }
    } catch (RuntimeException ex) {
      Logger.error(ex, "Could not delete tile {}", tile.getId());
      JOptionPane.showMessageDialog(this, "Could not delete tile " + tile.getId() + ". See the log for details.",
              "Tile deletion failed", JOptionPane.ERROR_MESSAGE);
      return;
    }

    Rectangle bounds = tile.getBounds();
    remove(tile);
    if (selectedTile == tile) {
      tile.setSelected(false);
      selectedTile = null;
    }
    revalidate();
    repaint(bounds);
    if (routesDialog != null && routesDialog.isVisible()) {
      routesDialog.refreshAfterTileDeletion();
    }
  }

  private void mouseDragAction(MouseEvent evt) {
    Point snapPoint = LayoutUtil.snapToGrid(evt.getPoint());
    Logger.trace("@ ({}, {}) snap: ({}, {}) ", evt.getX(), evt.getY(), snapPoint.x, snapPoint.y);

    if (selectedTile != null) { // && !snapPoint.equals(selectedTile.getCenter())) {
      setComponentZOrder(selectedTile, 0);
      Logger.trace("Dragging tile: {} @ {} to: ({}, {})", selectedTile.getId(), selectedTile.xyToString(), snapPoint.x, snapPoint.y);

      LayoutScale scale = LayoutScale.getInstance();
      if (!readonly) {
        if (TileCache.canMoveTo(selectedTile, snapPoint)) {
          selectedTile.setSelectedColor(Tile.DEFAULT_SELECTED_COLOR);
        } else {
          selectedTile.setSelectedColor(Tile.DEFAULT_WARN_COLOR);
        }

        int curX, curY;
        int grid = scale.scaledGrid();

        switch (selectedTile.getTileType()) {
          case BLOCK -> {
            if (selectedTile.isHorizontal()) {
              curX = scale.toDisplay(snapPoint.x) - grid - grid * 2;
              curY = scale.toDisplay(snapPoint.y) - grid;
            } else {
              curX = scale.toDisplay(snapPoint.x) - grid;
              curY = scale.toDisplay(snapPoint.y) - grid - grid * 2;
            }
          }
          case CROSS_SWITCH, CROSS -> {
            switch (selectedTile.getOrientation()) {
              case SOUTH -> {
                curX = scale.toDisplay(snapPoint.x) - grid;
                curY = scale.toDisplay(snapPoint.y) - grid;
              }
              case WEST -> {
                curX = scale.toDisplay(snapPoint.x) - grid - grid * 2;
                curY = scale.toDisplay(snapPoint.y) - grid;
              }
              case NORTH -> {
                curX = scale.toDisplay(snapPoint.x) - grid;
                curY = scale.toDisplay(snapPoint.y) - grid - grid * 2;
              }
              default -> {
                //East
                curX = scale.toDisplay(snapPoint.x) - grid;
                curY = scale.toDisplay(snapPoint.y) - grid;
              }
            }
          }
          default -> {
            curX = scale.toDisplay(snapPoint.x) - grid;
            curY = scale.toDisplay(snapPoint.y) - grid;
          }
        }
        Logger.trace("tile {} bounds[ x: {} y: {} w: {} h: {}", selectedTile.getId(), curX, curY, selectedTile.getWidth(), selectedTile.getHeight());
        selectedTile.setBounds(curX, curY, selectedTile.getWidth(), selectedTile.getHeight());
      }
    }
  }

  private void mouseReleasedAction(MouseEvent evt) {
    if (Mode.CONTROL.equals(mode)
            || evt.getButton() != MouseEvent.BUTTON1
            || selectedTile == null) {
      return;
    }

    Point snapPoint = LayoutUtil.snapToGrid(evt.getPoint());

    // Only validate and persist when the position changes.
    if (!snapPoint.equals(selectedTile.getCenter())) {
      if (TileCache.canMoveTo(selectedTile, snapPoint)) {
        TileCache.moveTo(selectedTile, snapPoint);
      }
    }

    // Always restore the correct appearance and bounds.
    selectedTile.setSelectedColor(Tile.DEFAULT_SELECTED_COLOR);
    selectedTile.setBounds(selectedTile.getTileBounds());
  }

  private void executeControlActionForTile(Tile tile) {
    TileBean.TileType tt = tile.getTileType();
    switch (tt) {
      case STRAIGHT -> {
      }
      case CURVED -> {
      }
      case SENSOR -> {
        //this.executor.execute(() -> toggleSensor((Sensor) tile));
      }
      case BLOCK -> {
        Logger.trace("Show BlockDialog for " + tile.getId());
        //show the Block control dialog so tha a locomotive can be assigned to the block
        Block block = (Block) tile;
        BlockControlDialog bcd = new BlockControlDialog(getParentFrame(), block);
        bcd.setVisible(true);

        Logger.trace("Block properties closed");
        repaint(block.getTileBounds());
      }
      case SIGNAL -> {
        //this.executor.execute(() -> toggleSignal((Signal) tile));
      }
      case SWITCH -> {
        //this.executor.execute(() -> toggleSwitch((Switch) tile));
      }
      case CROSS_SWITCH -> {
        //this.executor.execute(() -> toggleSwitch((Switch) tile));
      }
      default -> {
      }
    }
  }

  private void editSelectedTileProperties() {
    //the first tile should be the selected one
    @SuppressWarnings("unused")
    boolean showProperties = false;

    @SuppressWarnings("unused")
    boolean showFlip = false;

    @SuppressWarnings("unused")
    boolean showRotate = false;

    @SuppressWarnings("unused")
    boolean showMove = false;

    @SuppressWarnings("unused")
    boolean showDelete = false;

    if (selectedTile != null) {
      TileBean.TileType tt = selectedTile.getTileType();
      Logger.trace("Selected tile " + selectedTile.getId() + " TileType " + tt);

      switch (tt) {
        case END -> {
          showRotate = true;
          showDelete = true;
        }
        case STRAIGHT_DIR -> {
          showRotate = true;
          showDelete = true;
        }
        case STRAIGHT -> {
          showRotate = true;
          showDelete = true;
        }
        case CURVED -> {
          showRotate = true;
          showDelete = true;
        }
        case SENSOR -> {
          SensorDialog fbd = new SensorDialog(getParentFrame(), (Sensor) selectedTile);
          fbd.setVisible(true);
        }
        case SIGNAL -> {
          SignalDialog sd = new SignalDialog(getParentFrame(), (Signal) selectedTile);
          sd.setVisible(true);
        }
        case SWITCH -> {
          SwitchDialog td = new SwitchDialog(getParentFrame(), (Switch) selectedTile);
          td.setVisible(true);
        }
        case THREEWAY -> {
          SwitchDialog td = new SwitchDialog(getParentFrame(), (Switch) selectedTile);
          td.setVisible(true);
        }
        case CROSS_SWITCH -> {
          SwitchDialog td = new SwitchDialog(getParentFrame(), (Switch) selectedTile);
          td.setVisible(true);
        }
        case BLOCK -> {
          Logger.trace("Show BlockDialog for " + selectedTile.getId());
          BlockDialog bd = new BlockDialog(getParentFrame(), (Block) selectedTile, this);
          bd.setVisible(true);
        }
        default -> {
        }
      }
      //TODO: only repaint the edited tile?
      //repaint();
      repaint(selectedTile.getTileBounds());
    }
  }

  private void showBlockPopupMenu(Tile tile, Point p) {
    if (tile == null || p == null) {
      return;
    }
    //Check if automode is on etc
    //boolean autoPilotEnabled = AutoPilot.isAutoModeActive();
    boolean autoPilotEnabled = RailController.getInstance().isAutoModeActive();
    boolean hasLoco = ((Block) tile).getBlockBean().getLocomotive() != null;
    boolean isGhost = ((Block) tile).getBlockBean().getBlockState() == BlockState.GHOST;
    startLocomotiveMI.setEnabled(autoPilotEnabled && hasLoco);
    stopLocomotiveMI.setEnabled(autoPilotEnabled && hasLoco);
    removeLocMI.setEnabled(hasLoco);
    toggleLocomotiveDirectionMI.setEnabled(hasLoco);
    reverseArrivalSideMI.setEnabled(hasLoco);
    resetGhostMI.setEnabled(isGhost);
    toggleOutOfOrderMI.setEnabled(!hasLoco);

    if (BlockBean.BlockState.OUT_OF_ORDER == ((Block) tile).getBlockState()) {
      this.toggleOutOfOrderMI.setText("Enable Block");
    } else {
      this.toggleOutOfOrderMI.setText("Set Out of Order");
    }

    resetDispatcherMI.setEnabled(autoPilotEnabled && hasLoco);
    if (hasLoco && !this.resetDispatcherMI.isEnabled()) {
      //Dispatcher might still be active
      LocomotiveBean locomotiveBean = ((Block) tile).getBlockBean().getLocomotive();

      Dispatcher d = RailController.getInstance().getDispatcher(locomotiveBean);
      resetDispatcherMI.setEnabled(d != null && d.isLocomotiveStarted());
    }

    blockPopupMenu.show(this, p.x, p.y);
  }

  private void showOperationsPopupMenu(Tile tile, Point p) {
    if (tile == null || p == null) {
      return;
    }

    //which items should be shown
    boolean showProperties = false;
    boolean showFlip = false;
    @SuppressWarnings("UnusedAssignment")
    boolean showRotate = false;
    boolean showMove = false;
    @SuppressWarnings("UnusedAssignment")
    boolean showDelete = false;

    TileType tt = tile.getTileType();
    switch (tt) {
      case SENSOR -> {
        showProperties = true;
        showRotate = true;
        showDelete = true;
      }
      case BLOCK -> {
        showProperties = true;
        showRotate = true;
        showDelete = true;
      }
      case SIGNAL -> {
        showProperties = true;
        showRotate = true;
        showDelete = true;
      }
      case SWITCH -> {
        showProperties = true;
        showFlip = true;
        showRotate = true;
        showDelete = true;
      }
      case THREEWAY -> {
        showProperties = true;
        showFlip = true;
        showRotate = true;
        showDelete = true;
      }
      case CROSS_SWITCH -> {
        showProperties = true;
        showFlip = true;
        showRotate = true;
        showDelete = true;
      }
      default -> {
        showRotate = true;
        showDelete = true;
      }
    }
    this.xyMI.setVisible(true);

    String extra = "";
    if (tile instanceof Sensor s) {
      if (s.getSensorBean() != null) {
        extra = " " + s.getSensorBean().toString();
      }
    }

    this.xyMI.setText(tile.getId() + extra + " (" + p.x + "," + p.y + ") O: " + tile.getOrientation().getOrientation() + " D: " + tile.getDirection());

    this.propertiesMI.setVisible(showProperties);
    this.flipHorizontalMI.setVisible(showFlip);
    this.flipVerticalMI.setVisible(showFlip);
    this.rotateMI.setVisible(showRotate);
    this.moveMI.setVisible(showMove);
    this.deleteMI.setVisible(showDelete);
    this.operationsPM.show(this, p.x, p.y);
  }

  private JFrame getParentFrame() {
    JFrame frame = (JFrame) SwingUtilities.getRoot(this);
    return frame;
  }

  public void rotateSelectedTile() {
    Logger.trace("Selected Tile " + selectedTile.getId());
    selectedTile = TileCache.rotateTile(selectedTile);
    selectedTile.setBounds(selectedTile.getTileBounds());

    orientation = selectedTile.getOrientation();
  }

  public void flipSelectedTileHorizontal() {
    selectedTile = TileCache.flipHorizontal(selectedTile);
    selectedTile.setBounds(selectedTile.getTileBounds());
  }

  public void flipSelectedTileVertical() {
    selectedTile = TileCache.flipVertical(selectedTile);
    selectedTile.setBounds(selectedTile.getTileBounds());
  }

  void routeLayout() {
    if (routingLayout) {
      return;
    }
    routingLayout = true;
    executor.execute(() -> {
      try {
        routeLayoutWithAStar();
      } finally {
        SwingUtilities.invokeLater(() -> routingLayout = false);
      }
    });
  }

  private void routeLayoutWithAStar() {
    //Make sure the layout is saved
    TileCache.persistAllTiles();

    AStar astar = new AStar();
    astar.buildGraph(TileCache.getTiles());
    astar.routeAll();
    astar.persistRoutes();

    // Read the routes on the worker thread.
    List<RouteBean> routes = PersistenceFactory.getService().getRoutes();
    SwingUtilities.invokeLater(() -> {
      if (routesDialog.isVisible()) {
        routesDialog.displayRoutes(routes);
      }
    });
  }

  void showRoutesDialog() {
    routesDialog.setReadonly(readonly);
    routesDialog.setVisible(true);
  }

  /**
   * This method is called from within the constructor to initialize the form.<br>
   * WARNING: Do NOT modify this code. The content of this method is always regenerated by the Form Editor.
   */
  @SuppressWarnings("unchecked")
  // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
  private void initComponents() {

    straightPopupMenu = new JPopupMenu();
    verticalMI = new JMenuItem();
    horizontalMI = new JMenuItem();
    curvedPopupMenu = new JPopupMenu();
    rightMI = new JMenuItem();
    leftMI = new JMenuItem();
    operationsPM = new JPopupMenu();
    xyMI = new JMenuItem();
    propertiesMI = new JMenuItem();
    rotateMI = new JMenuItem();
    flipHorizontalMI = new JMenuItem();
    flipVerticalMI = new JMenuItem();
    moveMI = new JMenuItem();
    deleteMI = new JMenuItem();
    blockPopupMenu = new JPopupMenu();
    toggleOutOfOrderMI = new JMenuItem();
    resetGhostMI = new JMenuItem();
    startLocomotiveMI = new JMenuItem();
    stopLocomotiveMI = new JMenuItem();
    resetDispatcherMI = new JMenuItem();
    reverseArrivalSideMI = new JMenuItem();
    toggleLocomotiveDirectionMI = new JMenuItem();
    removeLocMI = new JMenuItem();
    blockPropertiesMI = new JMenuItem();
    addPopupMenu = new JPopupMenu();
    trackMenu = new JMenu();
    straightMI = new JMenuItem();
    straightDirectionMI = new JMenuItem();
    curvedMI = new JMenuItem();
    sensorMI = new JMenuItem();
    endTrackMI = new JMenuItem();
    switchMenu = new JMenu();
    turnoutLeftMI = new JMenuItem();
    turnoutRightMI = new JMenuItem();
    crossLeftMI = new JMenuItem();
    crossRightMI = new JMenuItem();
    signalMenu = new JMenu();
    signalMI = new JMenuItem();
    BlockMI = new JMenuItem();
    crossingMI = new JMenuItem();

    verticalMI.setText("Vertical");
    verticalMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        verticalMIActionPerformed(evt);
      }
    });
    straightPopupMenu.add(verticalMI);

    horizontalMI.setText("Horizontal");
    horizontalMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        horizontalMIActionPerformed(evt);
      }
    });
    straightPopupMenu.add(horizontalMI);

    rightMI.setText("Right");
    rightMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        rightMIActionPerformed(evt);
      }
    });
    curvedPopupMenu.add(rightMI);

    leftMI.setText("Left");
    leftMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        leftMIActionPerformed(evt);
      }
    });
    curvedPopupMenu.add(leftMI);

    xyMI.setText("x: y:");
    operationsPM.add(xyMI);

    propertiesMI.setText("Properties");
    propertiesMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        propertiesMIActionPerformed(evt);
      }
    });
    operationsPM.add(propertiesMI);

    rotateMI.setText("Rotate");
    rotateMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        rotateMIActionPerformed(evt);
      }
    });
    operationsPM.add(rotateMI);

    flipHorizontalMI.setText("Flip Horizontal");
    flipHorizontalMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        flipHorizontalMIActionPerformed(evt);
      }
    });
    operationsPM.add(flipHorizontalMI);

    flipVerticalMI.setText("Flip Vertical");
    flipVerticalMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        flipVerticalMIActionPerformed(evt);
      }
    });
    operationsPM.add(flipVerticalMI);

    moveMI.setText("Move");
    moveMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        moveMIActionPerformed(evt);
      }
    });
    operationsPM.add(moveMI);

    deleteMI.setText("Delete");
    deleteMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        deleteMIActionPerformed(evt);
      }
    });
    operationsPM.add(deleteMI);

    toggleOutOfOrderMI.setText("Set Out of Order");
    toggleOutOfOrderMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        toggleOutOfOrderMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(toggleOutOfOrderMI);

    resetGhostMI.setText("Reset Ghost");
    resetGhostMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        resetGhostMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(resetGhostMI);

    startLocomotiveMI.setText("Start Locomotive");
    startLocomotiveMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        startLocomotiveMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(startLocomotiveMI);

    stopLocomotiveMI.setText("Stop Locomotive");
    stopLocomotiveMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        stopLocomotiveMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(stopLocomotiveMI);

    resetDispatcherMI.setText("Reset Dispatcher");
    resetDispatcherMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        resetDispatcherMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(resetDispatcherMI);

    reverseArrivalSideMI.setText("Reverse Arrival Side");
    reverseArrivalSideMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        reverseArrivalSideMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(reverseArrivalSideMI);

    toggleLocomotiveDirectionMI.setText("Toggle Direction");
    toggleLocomotiveDirectionMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        toggleLocomotiveDirectionMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(toggleLocomotiveDirectionMI);

    removeLocMI.setText("Remove Locomotive");
    removeLocMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        removeLocMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(removeLocMI);

    blockPropertiesMI.setText("Properties");
    blockPropertiesMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        blockPropertiesMIActionPerformed(evt);
      }
    });
    blockPopupMenu.add(blockPropertiesMI);

    trackMenu.setText("Tracks");

    straightMI.setIcon(new ImageIcon(getClass().getResource("/media/new-straight.png"))); // NOI18N
    straightMI.setText("add Straight");
    straightMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        straightMIActionPerformed(evt);
      }
    });
    trackMenu.add(straightMI);

    straightDirectionMI.setIcon(new ImageIcon(getClass().getResource("/media/new-straightDirection.png"))); // NOI18N
    straightDirectionMI.setText("add Straight Direction");
    straightDirectionMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        straightDirectionMIActionPerformed(evt);
      }
    });
    trackMenu.add(straightDirectionMI);

    curvedMI.setIcon(new ImageIcon(getClass().getResource("/media/new-diagonal.png"))); // NOI18N
    curvedMI.setText("add Curved");
    curvedMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        curvedMIActionPerformed(evt);
      }
    });
    trackMenu.add(curvedMI);

    sensorMI.setIcon(new ImageIcon(getClass().getResource("/media/new-straight-feedback.png"))); // NOI18N
    sensorMI.setText("add Sensor");
    sensorMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        sensorMIActionPerformed(evt);
      }
    });
    trackMenu.add(sensorMI);

    endTrackMI.setIcon(new ImageIcon(getClass().getResource("/media/new-end-track.png"))); // NOI18N
    endTrackMI.setText("add End Track");
    endTrackMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        endTrackMIActionPerformed(evt);
      }
    });
    trackMenu.add(endTrackMI);

    addPopupMenu.add(trackMenu);

    switchMenu.setText("Switches");

    turnoutLeftMI.setIcon(new ImageIcon(getClass().getResource("/media/new-L-turnout.png"))); // NOI18N
    turnoutLeftMI.setText("add Left Turnout");
    turnoutLeftMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        turnoutLeftMIActionPerformed(evt);
      }
    });
    switchMenu.add(turnoutLeftMI);

    turnoutRightMI.setIcon(new ImageIcon(getClass().getResource("/media/new-R-turnout.png"))); // NOI18N
    turnoutRightMI.setText("add Right Turnout");
    turnoutRightMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        turnoutRightMIActionPerformed(evt);
      }
    });
    switchMenu.add(turnoutRightMI);

    crossLeftMI.setIcon(new ImageIcon(getClass().getResource("/media/new-cross-L.png"))); // NOI18N
    crossLeftMI.setText("add Left Cross");
    crossLeftMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        crossLeftMIActionPerformed(evt);
      }
    });
    switchMenu.add(crossLeftMI);

    crossRightMI.setIcon(new ImageIcon(getClass().getResource("/media/new-cross-R.png"))); // NOI18N
    crossRightMI.setText("add Right Cross");
    crossRightMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        crossRightMIActionPerformed(evt);
      }
    });
    switchMenu.add(crossRightMI);

    addPopupMenu.add(switchMenu);

    signalMenu.setText("Signals");

    signalMI.setIcon(new ImageIcon(getClass().getResource("/media/new-straight-signal.png"))); // NOI18N
    signalMI.setText("add Signal");
    signalMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        signalMIActionPerformed(evt);
      }
    });
    signalMenu.add(signalMI);

    addPopupMenu.add(signalMenu);

    BlockMI.setIcon(new ImageIcon(getClass().getResource("/media/new-block.png"))); // NOI18N
    BlockMI.setText("add Block");
    BlockMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        BlockMIActionPerformed(evt);
      }
    });
    addPopupMenu.add(BlockMI);

    crossingMI.setIcon(new ImageIcon(getClass().getResource("/media/new-crossing.png"))); // NOI18N
    crossingMI.setText("add Crossing");
    crossingMI.addActionListener(new ActionListener() {
      public void actionPerformed(ActionEvent evt) {
        crossingMIActionPerformed(evt);
      }
    });
    addPopupMenu.add(crossingMI);

    setBackground(new Color(255, 255, 255));
    setPreferredSize(new Dimension(1000, 760));
    addMouseMotionListener(new MouseMotionAdapter() {
      public void mouseDragged(MouseEvent evt) {
        formMouseDragged(evt);
      }
      public void mouseMoved(MouseEvent evt) {
        formMouseMoved(evt);
      }
    });
    addMouseListener(new MouseAdapter() {
      public void mousePressed(MouseEvent evt) {
        formMousePressed(evt);
      }
      public void mouseReleased(MouseEvent evt) {
        formMouseReleased(evt);
      }
    });
    setLayout(null);
    getAccessibleContext().setAccessibleParent(this);
  }// </editor-fold>//GEN-END:initComponents

  private void formMousePressed(MouseEvent evt) {//GEN-FIRST:event_formMousePressed
    mousePressedAction(evt);
  }//GEN-LAST:event_formMousePressed

  private void formMouseReleased(MouseEvent evt) {//GEN-FIRST:event_formMouseReleased
    mouseReleasedAction(evt);
  }//GEN-LAST:event_formMouseReleased

  private void horizontalMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_horizontalMIActionPerformed
    Logger.trace(this.orientation + ", " + evt.getModifiers() + ", " + evt.paramString());

    if (this.mouseLocation != null && evt.getModifiers() == ActionEvent.MOUSE_EVENT_MASK) {
      this.mouseLocation = null;
    }
  }//GEN-LAST:event_horizontalMIActionPerformed

  private void verticalMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_verticalMIActionPerformed
    Logger.trace(this.orientation + ", " + evt.getModifiers() + ", " + evt.paramString());

    if (this.mouseLocation != null && evt.getModifiers() == ActionEvent.MOUSE_EVENT_MASK) {
      this.mouseLocation = null;
    }
  }//GEN-LAST:event_verticalMIActionPerformed

  private void rightMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_rightMIActionPerformed
    Logger.trace(this.orientation + ", " + evt.getModifiers() + ", " + evt.paramString());

    if (this.mouseLocation != null && evt.getModifiers() == ActionEvent.MOUSE_EVENT_MASK) {
      this.mouseLocation = null;
    }
  }//GEN-LAST:event_rightMIActionPerformed

  private void leftMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_leftMIActionPerformed
    Logger.trace(this.orientation + ", " + evt.getModifiers() + ", " + evt.paramString());

    if (this.mouseLocation != null && evt.getModifiers() == ActionEvent.MOUSE_EVENT_MASK) {
      this.mouseLocation = null;
    }
  }//GEN-LAST:event_leftMIActionPerformed

  private void formMouseMoved(MouseEvent evt) {//GEN-FIRST:event_formMouseMoved
    mouseMoveAction(evt);
  }//GEN-LAST:event_formMouseMoved

  private void rotateMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_rotateMIActionPerformed
    rotateSelectedTile();
  }//GEN-LAST:event_rotateMIActionPerformed

  private void flipHorizontalMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_flipHorizontalMIActionPerformed
    flipSelectedTileHorizontal();
  }//GEN-LAST:event_flipHorizontalMIActionPerformed

  private void flipVerticalMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_flipVerticalMIActionPerformed
    flipSelectedTileVertical();
  }//GEN-LAST:event_flipVerticalMIActionPerformed

  private void moveMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_moveMIActionPerformed
    //this.mode = Mode.MOVE;
  }//GEN-LAST:event_moveMIActionPerformed

  private void deleteMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_deleteMIActionPerformed
    deleteSelectedTile();
  }//GEN-LAST:event_deleteMIActionPerformed

  private void propertiesMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_propertiesMIActionPerformed
    editSelectedTileProperties();
  }//GEN-LAST:event_propertiesMIActionPerformed

  private void formMouseDragged(MouseEvent evt) {//GEN-FIRST:event_formMouseDragged
    mouseDragAction(evt);
  }//GEN-LAST:event_formMouseDragged

  private void startLocomotiveMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_startLocomotiveMIActionPerformed
    if (selectedTile != null && selectedTile.isBlock() && selectedTile.getLocomotive() != null) {
      LocomotiveBean locomotive = selectedTile.getLocomotive();
      //executor.execute(() -> AutoPilot.startStopLocomotive(locomotive, true));
      RailController.getInstance().startLocomotive(locomotive, true);
    }
  }//GEN-LAST:event_startLocomotiveMIActionPerformed

  private void stopLocomotiveMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_stopLocomotiveMIActionPerformed
    if (selectedTile != null && selectedTile.isBlock() && selectedTile.getLocomotive() != null) {
      LocomotiveBean locomotive = selectedTile.getLocomotive();
      //executor.execute(() -> AutoPilot.startStopLocomotive(locomotive, false));
      RailController.getInstance().stopLocomotive(locomotive);
    }
  }//GEN-LAST:event_stopLocomotiveMIActionPerformed

  private void resetDispatcherMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_resetDispatcherMIActionPerformed
    if (this.selectedTile != null) {
      Block block = (Block) selectedTile;
      LocomotiveBean locomotive = block.getBlockBean().getLocomotive();

      executor.execute(() -> {
        RailController.getInstance().resetDispatcher(locomotive);

        //repaint();
      });
    }
  }//GEN-LAST:event_resetDispatcherMIActionPerformed

  private void removeLocMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_removeLocMIActionPerformed
    if (selectedTile != null && selectedTile.isBlock()) {
      LocomotiveBean locomotive = selectedTile.getLocomotive();
      locomotive.setDispatcherDirection(null);

      selectedTile.setLocomotive(null);
      //Set all default which belong to a free block
      selectedTile.setBlockState(BlockState.FREE);
      selectedTile.setDepartureSuffix(null);
      selectedTile.setLogicalDirection(null);

      executor.execute(() -> {
        PersistenceFactory.getService().persist(selectedTile.getBlockBean());
        PersistenceFactory.getService().persist(locomotive);

        RailController.getInstance().removeLocomotive(locomotive);
      });
    }
  }//GEN-LAST:event_removeLocMIActionPerformed

  private void blockPropertiesMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_blockPropertiesMIActionPerformed
    if (selectedTile != null && selectedTile.isBlock()) {
      //show the Block control dialog so tha a locomotive can be assigned to the block
      BlockControlDialog bcd = new BlockControlDialog(getParentFrame(), (Block) selectedTile);
      bcd.setVisible(true);

      repaint(selectedTile.getTileBounds());
    }
  }//GEN-LAST:event_blockPropertiesMIActionPerformed

  private void reverseArrivalSideMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_reverseArrivalSideMIActionPerformed
    if (selectedTile != null) {
      Block block = (Block) selectedTile;

      block.reverseArrival();
      //logicaldirection?
      executor.execute(() -> {
        PersistenceFactory.getService().persist(block.getBlockBean());
      });
    }
  }//GEN-LAST:event_reverseArrivalSideMIActionPerformed

  private void toggleLocomotiveDirectionMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_toggleLocomotiveDirectionMIActionPerformed
    if (selectedTile != null) {
      Block block = (Block) selectedTile;
      LocomotiveBean locomotive = block.getLocomotive();

      LocomotiveBean.Direction curDir;
      if (block.getLogicalDirection() != null) {
        curDir = block.getLogicalDirection();
      } else {
        curDir = locomotive.getDirection();
      }
      LocomotiveBean.Direction newDir = LocomotiveBean.toggle(curDir);
      block.setLogicalDirection(newDir);
      Logger.trace(block.getId() + " LogicalDir changed from " + curDir + " to " + newDir + " for " + locomotive.getName());
      locomotive.setDirection(newDir);

      //this.executor.execute(() -> {
      PersistenceFactory.getService().persist(block.getTileBean());
      PersistenceFactory.getService().persist(locomotive);
      //});
    }
  }//GEN-LAST:event_toggleLocomotiveDirectionMIActionPerformed

  private void toggleOutOfOrderMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_toggleOutOfOrderMIActionPerformed
    if (this.selectedTile != null) {
      Block block = (Block) selectedTile;
      BlockState currentState = block.getBlockState();
      if (BlockState.FREE == currentState) {
        block.setBlockState(BlockState.OUT_OF_ORDER);
      } else if (BlockState.OUT_OF_ORDER == currentState) {
        block.setBlockState(BlockState.FREE);
      }

      if (currentState != block.getBlockState()) {
        this.executor.execute(() -> {
          PersistenceFactory.getService().persist(block.getBlockBean());
        });
      }
    }
  }//GEN-LAST:event_toggleOutOfOrderMIActionPerformed

  private void resetGhostMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_resetGhostMIActionPerformed
    if (this.selectedTile != null) {
      Block block = (Block) selectedTile;
      BlockBean.BlockState currentState = block.getBlockState();

      if (BlockBean.BlockState.GHOST == currentState) {
        if (block.getLocomotive() != null) {
          block.setBlockState(BlockBean.BlockState.OCCUPIED);
        } else {
          block.setBlockState(BlockBean.BlockState.FREE);
        }
        this.executor.execute(() -> {
          PersistenceFactory.getService().persist(block.getBlockBean());
        });
      }
    }
  }//GEN-LAST:event_resetGhostMIActionPerformed

  private void sensorMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_sensorMIActionPerformed
    addTile(TileType.SENSOR, Direction.CENTER);
  }//GEN-LAST:event_sensorMIActionPerformed

  private void straightMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_straightMIActionPerformed
    addTile(TileType.STRAIGHT, Direction.CENTER);
  }//GEN-LAST:event_straightMIActionPerformed

  private void straightDirectionMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_straightDirectionMIActionPerformed
    addTile(TileType.STRAIGHT_DIR, Direction.CENTER);
  }//GEN-LAST:event_straightDirectionMIActionPerformed

  private void curvedMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_curvedMIActionPerformed
    addTile(TileType.CURVED, Direction.CENTER);
  }//GEN-LAST:event_curvedMIActionPerformed

  private void endTrackMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_endTrackMIActionPerformed
    addTile(TileType.END, Direction.CENTER);
  }//GEN-LAST:event_endTrackMIActionPerformed

  private void turnoutLeftMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_turnoutLeftMIActionPerformed
    addTile(TileType.SWITCH, Direction.LEFT);
  }//GEN-LAST:event_turnoutLeftMIActionPerformed

  private void turnoutRightMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_turnoutRightMIActionPerformed
    addTile(TileType.SWITCH, Direction.RIGHT);
  }//GEN-LAST:event_turnoutRightMIActionPerformed

  private void crossLeftMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_crossLeftMIActionPerformed
    addTile(TileType.CROSS_SWITCH, Direction.LEFT);
  }//GEN-LAST:event_crossLeftMIActionPerformed

  private void crossRightMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_crossRightMIActionPerformed
    addTile(TileType.CROSS_SWITCH, Direction.RIGHT);
  }//GEN-LAST:event_crossRightMIActionPerformed

  private void signalMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_signalMIActionPerformed
    addTile(TileType.SIGNAL, Direction.CENTER);
  }//GEN-LAST:event_signalMIActionPerformed

  private void BlockMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_BlockMIActionPerformed
    addTile(TileType.BLOCK, Direction.CENTER);
  }//GEN-LAST:event_BlockMIActionPerformed

  private void crossingMIActionPerformed(ActionEvent evt) {//GEN-FIRST:event_crossingMIActionPerformed
    addTile(TileType.CROSSING, Direction.CENTER);
  }//GEN-LAST:event_crossingMIActionPerformed

  private class TileBeanDropHandler extends TransferHandler {

    private static final long serialVersionUID = -8292030226504385245L;

    @Override
    public boolean canImport(TransferSupport support) {
      support.isDataFlavorSupported(TileBean.TILE_BEAN_FLAVOR);
      return support.isDataFlavorSupported(TileBean.TILE_BEAN_FLAVOR) && !readonly;
    }

    @Override
    public boolean importData(TransferSupport support) {
      if (!canImport(support)) {
        return false;
      }

      try {
        Transferable transferable = support.getTransferable();
        TileBean tb = (TileBean) transferable.getTransferData(TileBean.TILE_BEAN_FLAVOR);

        TileType tileType = tb.getTileType();
        Orientation orientation = getOrientation();
        Direction direction = tb.getDirection();
        Point dropPoint = LayoutUtil.snapToGrid(support.getDropLocation().getDropPoint());

        if (TileType.NONE != tileType) {
          Logger.trace("Dropping: {} @ ({}, {})", tb.getName(), dropPoint.x, dropPoint.y);
          Tile newTile = addTile(dropPoint, tileType, orientation, direction, true, showCenter);
          return newTile != null;
        } else {
          Logger.trace("Resetting selection...");
          resetSelection();
          return false;
        }
      } catch (UnsupportedFlavorException | IOException e) {
        // Handle potential exceptions.
        Logger.error(e);
        return false;
      }
    }
  }


  // Variables declaration - do not modify//GEN-BEGIN:variables
  private JMenuItem BlockMI;
  private JPopupMenu addPopupMenu;
  private JPopupMenu blockPopupMenu;
  private JMenuItem blockPropertiesMI;
  private JMenuItem crossLeftMI;
  private JMenuItem crossRightMI;
  private JMenuItem crossingMI;
  private JMenuItem curvedMI;
  private JPopupMenu curvedPopupMenu;
  private JMenuItem deleteMI;
  private JMenuItem endTrackMI;
  private JMenuItem flipHorizontalMI;
  private JMenuItem flipVerticalMI;
  private JMenuItem horizontalMI;
  private JMenuItem leftMI;
  private JMenuItem moveMI;
  private JPopupMenu operationsPM;
  private JMenuItem propertiesMI;
  private JMenuItem removeLocMI;
  private JMenuItem resetDispatcherMI;
  private JMenuItem resetGhostMI;
  private JMenuItem reverseArrivalSideMI;
  private JMenuItem rightMI;
  private JMenuItem rotateMI;
  private JMenuItem sensorMI;
  private JMenuItem signalMI;
  private JMenu signalMenu;
  private JMenuItem startLocomotiveMI;
  private JMenuItem stopLocomotiveMI;
  private JMenuItem straightDirectionMI;
  private JMenuItem straightMI;
  private JPopupMenu straightPopupMenu;
  private JMenu switchMenu;
  private JMenuItem toggleLocomotiveDirectionMI;
  private JMenuItem toggleOutOfOrderMI;
  private JMenu trackMenu;
  private JMenuItem turnoutLeftMI;
  private JMenuItem turnoutRightMI;
  private JMenuItem verticalMI;
  private JMenuItem xyMI;
  // End of variables declaration//GEN-END:variables
}
