/*
 * Copyright 2026 Frans Jacobs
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
package jcs.ui.panel;

import java.awt.datatransfer.Clipboard;
import java.util.List;
import javax.swing.JTable;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import jcs.entities.TileBean;
import jcs.ui.table.model.TileBeanTableModel;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class TileBeanTablePanelTest {

  @ParameterizedTest
  @EnumSource(value = SortOrder.class, names = {"ASCENDING", "DESCENDING"})
  void sortedDragExportsTheVisibleTileAndItsImage(SortOrder order) throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      JTable table = createPaletteTable();
      table.getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(0, order)));
      table.setRowSelectionInterval(0, 0);

      TileBeanTableModel model = (TileBeanTableModel) table.getModel();
      int modelRow = table.convertRowIndexToModel(0);
      assertNotEquals(0, modelRow, "The sort must move a different tile into the first row");
      TileBean expectedTile = model.getTileBean(modelRow);
      assertEquals(expectedTile.getName(), table.getValueAt(0, 0));

      // The local clipboard uses the same TransferHandler payload as a drag.
      Clipboard clipboard = new Clipboard("palette test");
      TransferHandler handler = table.getTransferHandler();
      handler.exportToClipboard(table, clipboard, TransferHandler.COPY);

      assertSame(expectedTile, assertDoesNotThrow(() -> clipboard.getData(TileBean.TILE_BEAN_FLAVOR)));
      assertSame(expectedTile.getTileIcon().getImage(), handler.getDragImage());
    });
  }

  @Test
  void noSelectionExportsNothing() throws Exception {
    SwingUtilities.invokeAndWait(() -> {
      JTable table = createPaletteTable();
      Clipboard clipboard = new Clipboard("palette test");

      table.getTransferHandler().exportToClipboard(table, clipboard, TransferHandler.COPY);

      assertNull(clipboard.getContents(null));
    });
  }

  private static JTable createPaletteTable() {
    TileBeanTableModel model = new TileBeanTableModel();
    model.refresh();
    JTable table = new JTable(model);
    table.setAutoCreateRowSorter(true);
    table.setTransferHandler(new TileBeanTablePanel.TileBeanTransferHandler());
    return table;
  }
}
