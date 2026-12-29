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
package jcs.ui.layout.tiles;

import com.dieselpoint.norm.Database;
import com.dieselpoint.norm.DbException;
import java.awt.Point;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import jcs.entities.BlockBean;
import jcs.entities.RouteBean;
import jcs.entities.RouteElementBean;
import jcs.entities.TileBean;
import jcs.persistence.H2PersistenceService;
import jcs.persistence.sqlmakers.H2SqlMaker;
import org.h2.tools.RunScript;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TileDeletionTest {

  private Connection keeper;
  private InMemoryPersistence persistence;

  @BeforeEach
  void createLayoutDatabase() throws Exception {
    String url = "jdbc:h2:mem:tile_deletion_" + UUID.randomUUID() + ";DATABASE_TO_LOWER=TRUE";
    keeper = DriverManager.getConnection(url, "sa", "");
    try (var schema = new InputStreamReader(
            TileDeletionTest.class.getResourceAsStream("/empty-jcs.sql"), StandardCharsets.UTF_8)) {
      RunScript.execute(keeper, schema);
    }
    persistence = new InMemoryPersistence(url + ";SCHEMA=jcs");
  }

  @AfterEach
  void closeLayoutDatabase() throws Exception {
    try {
      if (persistence != null) {
        persistence.close();
      }
    } finally {
      if (keeper != null) {
        keeper.close();
      }
    }
  }

  @Test
  void deletesEveryRouteThroughAnIntermediateTileAndKeepsUnrelatedRoutes() {
    TileBean left = tile("bk-1", TileBean.TileType.BLOCK, 40);
    TileBean middle = tile("sw-1", TileBean.TileType.SWITCH, 100);
    TileBean right = tile("bk-2", TileBean.TileType.BLOCK, 160);
    TileBean siding = tile("bk-3", TileBean.TileType.BLOCK, 220);
    persistence.execute("""
            insert into accessories (id, address, name, type, command_station_id)
            values ('test-turnout', 31, 'Turnout 31', 'rechtsweiche', 'virtual')
            """);
    middle.setAccessoryId("test-turnout");
    persistence.persist(middle);
    route("outward", left, right, left, middle, middle, right);
    route("return", right, left, right, middle, left);
    route("unrelated", right, siding, right, siding);

    List<String> deletedRoutes = new ArrayList<>();
    persistence.addPropertyChangeListener(event -> {
      if ("data.route.deleted".equals(event.getPropertyName())) {
        deletedRoutes.add(((RouteBean) event.getOldValue()).getId());
        assertNull(persistence.getTileBean(middle.getId()), "Deletion events must follow the commit");
      }
    });

    persistence.remove(middle);

    assertNull(persistence.getTileBean(middle.getId()));
    assertNull(persistence.getRoute("outward"));
    assertNull(persistence.getRoute("return"));
    assertEquals(2, deletedRoutes.size());
    assertEquals(Set.of("outward", "return"), Set.copyOf(deletedRoutes));
    assertEquals(2, persistence.getRoute("unrelated").getRouteElements().size());
    assertEquals(2L, persistence.count("select count(*) from route_elements"));
    assertNotNull(persistence.getAccessory("test-turnout"));
  }

  @Test
  void deletesEndpointRoutesAndStationLinksUsingADetachedTileBean() {
    TileBean block = tile("bk-1", TileBean.TileType.BLOCK, 40);
    TileBean other = tile("bk-2", TileBean.TileType.BLOCK, 100);
    stationBlock(block);
    // Endpoint routes can exist even when their element lists have no matching tile.
    route("leaving", block, other, other);
    route("arriving", other, block, other);
    TileBean detached = new TileBean();
    detached.setId(block.getId());

    persistence.remove(detached);

    assertNull(persistence.getTileBean(block.getId()));
    assertNull(persistence.getBlockByTileId(block.getId()));
    assertNull(persistence.getRoute("leaving"));
    assertNull(persistence.getRoute("arriving"));
    assertEquals(0L, persistence.count("select count(*) from station_blocks"));
    assertEquals(1L, persistence.count("select count(*) from stations"));
    assertNotNull(persistence.getBlockByTileId(other.getId()));
  }

  @Test
  void rejectedDeletionKeepsTheTileInTheCacheAndRollsBackBeforeRetry() throws Exception {
    TileBean block = tile("bk-1", TileBean.TileType.BLOCK, 40);
    TileBean other = tile("bk-2", TileBean.TileType.BLOCK, 100);
    stationBlock(block);
    route("leaving", block, other, block, other);
    // Fail the final write, after route and block rows would have been deleted.
    persistence.execute("create table deletion_guard (tile_id varchar(255) references tiles(id))");
    persistence.execute("insert into deletion_guard values (?)", block.getId());
    List<String> deletionEvents = new ArrayList<>();
    persistence.addPropertyChangeListener(event -> deletionEvents.add(event.getPropertyName()));

    Field cacheService = TileCache.class.getDeclaredField("persistenceService");
    cacheService.setAccessible(true);
    Object previousService = cacheService.get(null);
    Tile tile = TileCache.createTile(persistence.getTileBean(block.getId()), false);
    Point center = tile.getCenter();
    Set<Point> altPoints = tile.getAltPoints();
    assertFalse(altPoints.isEmpty(), "Exercise the additional hit-test points of a block");
    cacheService.set(null, persistence);
    try {
      TileCache.addTile(tile);

      assertThrows(DbException.class, () -> TileCache.deleteTile(tile));

      assertSame(tile, TileCache.findTile(tile.getId()));
      assertSame(tile, TileCache.findTile(center));
      for (Point point : altPoints) {
        assertSame(tile, TileCache.findTile(point));
      }
      assertNotNull(persistence.getTileBean(block.getId()));
      assertNotNull(persistence.getBlockByTileId(block.getId()));
      assertEquals(2, persistence.getRoute("leaving").getRouteElements().size());
      assertEquals(1L, persistence.count("select count(*) from station_blocks"));
      assertTrue(deletionEvents.isEmpty());

      persistence.execute("delete from deletion_guard");
      assertTrue(TileCache.deleteTile(tile));

      assertNull(TileCache.findTile(tile.getId()));
      assertNull(TileCache.findTile(center));
      for (Point point : altPoints) {
        assertNull(TileCache.findTile(point));
      }
      assertNull(persistence.getTileBean(block.getId()));
      assertNull(persistence.getBlockByTileId(block.getId()));
      assertNull(persistence.getRoute("leaving"));
      assertEquals(0L, persistence.count("select count(*) from station_blocks"));
      assertEquals(List.of("data.route.deleted", "data.block.deleted", "data.tile.deleted"), deletionEvents);
    } finally {
      TileCache.idMap.remove(tile.getId(), tile);
      TileCache.centerPointMap.remove(center, tile);
      for (Point point : altPoints) {
        TileCache.altPointMap.remove(point, tile);
      }
      cacheService.set(null, previousService);
    }
  }

  private TileBean tile(String id, TileBean.TileType type, int x) {
    TileBean tile = new TileBean(id, type, TileBean.Orientation.EAST, x, 40);
    if (type == TileBean.TileType.BLOCK) {
      BlockBean block = new BlockBean(tile);
      block.setId(id);
      block.setMinWaitTime(0);
      tile.setBlockBean(block);
    }
    return persistence.persist(tile);
  }

  private void route(String id, TileBean from, TileBean to, TileBean... path) {
    RouteBean route = new RouteBean(id, from.getId(), "+", to.getId(), "-");
    List<RouteElementBean> elements = new ArrayList<>();
    for (int i = 0; i < path.length; i++) {
      elements.add(new RouteElementBean(id, "node-" + i, path[i].getId(), null, i));
    }
    route.setRouteElements(elements);
    persistence.persist(route);
  }

  private void stationBlock(TileBean tile) {
    persistence.execute("insert into stations (id, name) values ('station-1', 'Test Station')");
    persistence.execute("insert into station_blocks (id, station_id, block_id) values (?, ?, ?)",
            "station-1-block", "station-1", tile.getId());
  }

  private static class InMemoryPersistence extends H2PersistenceService {

    InMemoryPersistence(String jdbcUrl) {
      database = new Database();
      database.setJdbcUrl(jdbcUrl);
      database.setUser("sa");
      database.setPassword("");
      database.setSqlMaker(new H2SqlMaker());
    }

    @Override
    protected void connect() {
      // The test provides its own database instead of the user's layout database.
    }

    @Override
    protected void setJCSPropertiesAsSystemProperties() {
    }

    void execute(String sql, Object... args) {
      database.sql(sql, args).execute();
    }

    long count(String sql) {
      return database.sql(sql).first(Long.class);
    }

    void close() {
      database.close();
    }
  }
}
