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
package jcs.persistence;

import com.dieselpoint.norm.Database;
import com.dieselpoint.norm.DbException;
import com.dieselpoint.norm.Transaction;
import java.awt.Image;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import jcs.entities.AccessoryBean;
import jcs.entities.BlockBean;
import jcs.entities.CommandStationBean;
import jcs.entities.FunctionBean;
import jcs.entities.JCSPropertyBean;
import jcs.entities.LocomotiveBean;
import jcs.entities.LocomotiveBean.DecoderType;
import jcs.entities.RouteBean;
import jcs.entities.RouteElementBean;
import jcs.entities.SensorBean;
import jcs.entities.StationBean;
import jcs.entities.StationBlockBean;
import jcs.entities.TileBean;
import jcs.persistence.sqlmakers.H2SqlMaker;
import org.tinylog.Logger;

public class H2PersistenceService implements PersistenceService {

  protected Database database;

  protected final HashMap<String, Image> imageCache;
  protected final HashMap<String, Image> functionImageCache;
  protected final HashSet<String> nullFunctionImages;
  protected final PropertyChangeSupport changeSupport;

  public H2PersistenceService() {
    initConnect();
    imageCache = new HashMap<>();
    functionImageCache = new HashMap<>();
    nullFunctionImages = new HashSet<>();
    changeSupport = new PropertyChangeSupport(this);
    postInit();
  }

  private void initConnect() {
    connect();
  }

  private void postInit() {
    setJCSPropertiesAsSystemProperties();
  }

  protected void connect() {
    Logger.debug("Connecting to: " + System.getProperty("norm.jdbcUrl") + " with db user: " + System.getProperty("norm.user"));
    database = new Database();
    database.setSqlMaker(new H2SqlMaker());
  }

  @Override
  public void addPropertyChangeListener(PropertyChangeListener listener) {
    changeSupport.addPropertyChangeListener(listener);
  }

  @Override
  public void removePropertyChangeListener(PropertyChangeListener listener) {
    changeSupport.removePropertyChangeListener(listener);
  }

  @Override
  public List<JCSPropertyBean> getProperties() {
    List<JCSPropertyBean> props = database.results(JCSPropertyBean.class);
    return props;
  }

  @Override
  public JCSPropertyBean getProperty(String key) {
    JCSPropertyBean property = database.where("p_key=?", key).first(JCSPropertyBean.class);
    return property;
  }

  @Override
  public JCSPropertyBean persist(JCSPropertyBean property) {
    JCSPropertyBean oldProp = database.where("p_key=?", property.getKey()).first(JCSPropertyBean.class);
    if (oldProp != null) {
      int rows = database.update(property).getRowsAffected();
      Logger.trace(rows + " rows updated");
    } else {
      int rows = database.insert(property).getRowsAffected();
      Logger.trace(rows + " rows inserted");
    }
    changeSupport.firePropertyChange("data.property", oldProp, property);
    return property;
  }

  @Override
  public void remove(JCSPropertyBean property) {
    int rows = database.delete(property).getRowsAffected();
    Logger.trace(rows + " rows deleted");
    changeSupport.firePropertyChange("data.property.deleted", property, null);
  }

  @Override
  public List<SensorBean> getAllSensors() {
    List<SensorBean> sensors = database.results(SensorBean.class);
    return sensors;
  }

  @Override
  public List<SensorBean> getSensors() {
    String commandStationId = getDefaultCommandStation().getId();
    return getSensorsByCommandStationId(commandStationId);
  }

  @Override
  public List<SensorBean> getSensorsByCommandStationId(String commandStationId) {
    List<SensorBean> sensors = database.where("command_station_id=?", commandStationId).orderBy("id").results(SensorBean.class);
    return sensors;
  }

  @Override
  public List<SensorBean> getAssignedSensors() {
    List<TileBean> sensorTiles = getTileBeansByTileType(TileBean.TileType.SENSOR);
    List<SensorBean> assignedSensors = new ArrayList<>(sensorTiles.size());

    for (TileBean s : sensorTiles) {
      if (s.getSensorBean() != null) {
        assignedSensors.add(s.getSensorBean());
      }
    }
    return assignedSensors;
  }

  @Override
  public SensorBean getSensor(Integer deviceId, Integer contactId) {
    Object[] args = new Object[]{deviceId, contactId};
    SensorBean sensor = database.where("device_id=? and contact_id=?", args).first(SensorBean.class);
    return sensor;
  }

  @Override
  public SensorBean getSensor(String commandStationId, Integer busNr, Integer deviceId, Integer contactId) {
    return database.where("command_station_id=? and bus_nr=? and device_id=? and contact_id=?",
            commandStationId, busNr, deviceId, contactId).first(SensorBean.class);
  }

  @Override
  public SensorBean getSensor(Integer id) {
    SensorBean sensor = database.where("id=?", id).first(SensorBean.class);
    return sensor;
  }

  @Override
  public SensorBean persist(SensorBean sensor) {
    SensorBean prev = database.where("id=?", sensor.getId()).first(SensorBean.class);

    if (prev != null) {
      database.update(sensor);
    } else {
      database.insert(sensor);
    }

    changeSupport.firePropertyChange("data.sensor", prev, sensor);
    return sensor;
  }

  @Override
  public List<SensorBean> persistSensorBeans(List<SensorBean> sensors) {
    sensors.forEach(s -> persist(s));
    return sensors;
  }

  @Override
  public void remove(SensorBean sensor) {
    // First ensure the linked tile records are decoupled
    database.sql("update tiles set sensor_id = null where sensor_id = ?", sensor.getId()).execute();
    // Also update the blocks
    database.sql("update blocks set min_sensor_id = null where min_sensor_id = ?", sensor.getId()).execute();
    database.sql("update blocks set plus_sensor_id = null where plus_sensor_id = ?", sensor.getId()).execute();

    int rows = database.delete(sensor).getRowsAffected();
    Logger.trace(sensor + " rows + " + rows + " deleted");
    changeSupport.firePropertyChange("data.sensor.deleted", sensor, null);
  }

  @Override
  public void removeAllSensors() {
    // First ensure the linked tile records are decoupled
    database.sql("update tiles set sensor_id = null").execute();
    // Also update the blocks
    database.sql("update blocks set min_sensor_id = null").execute();
    database.sql("update blocks set plus_sensor_id = null").execute();

    int rows = database.sql("delete from sensors").execute().getRowsAffected();
    Logger.trace("All " + rows + " Sensors deleted");
  }

  @Override
  public List<FunctionBean> getLocomotiveFunctions(LocomotiveBean locomotive) {
    Long locomotiveId = locomotive.getId();
    String commandStationId = locomotive.getCommandStationId();

    List<FunctionBean> locFunctions = database.where("locomotive_id=?", locomotiveId).orderBy("f_number").results(FunctionBean.class);

    for (FunctionBean fb : locFunctions) {
      if (CommandStationBean.ESU_ECOS.equals(commandStationId)) {
        String ico = fb.getIcon();
        String path = "/media/esu/f" + ico + ".png";

        fb.setInActiveIconImage(getFunctionImage(path));
        fb.setActiveIconImage(getFunctionImage(path));

        //   reverseButton.setIcon(new javax.swing.ImageIcon(getClass().getResource("/media/left-24.png")));
      } else {
        fb.setInActiveIconImage(getFunctionImage(fb.getInActiveIcon()));
        fb.setActiveIconImage(getFunctionImage(fb.getActiveIcon()));
      }
    }
    return locFunctions;
  }

  @Override
  public FunctionBean getLocomotiveFunction(LocomotiveBean locomotive, Integer number) {
    Long locomotiveId = locomotive.getId();
    String commandStationId = locomotive.getCommandStationId();

    FunctionBean fb = database.where("locomotive_id=? and f_number=?", locomotiveId, number).first(FunctionBean.class);
    if (fb != null) {
      if (CommandStationBean.ESU_ECOS.equals(commandStationId)) {

      } else {
        fb.setInActiveIconImage(getFunctionImage(fb.getInActiveIcon()));
        fb.setActiveIconImage(getFunctionImage(fb.getActiveIcon()));
      }
    }
    return fb;
  }

  @Override
  public FunctionBean getLocomotiveFunction(Long locomotiveId, Integer number) {
    //String commandStationId = getDefaultCommandStation().getId();

    FunctionBean fb = database.where("locomotive_id=? and f_number=?", locomotiveId, number).first(FunctionBean.class);
    if (fb != null) {
      fb.setInActiveIconImage(getFunctionImage(fb.getInActiveIcon()));
      fb.setActiveIconImage(getFunctionImage(fb.getActiveIcon()));
    }
    return fb;
  }

  @Override
  public LocomotiveBean getLocomotive(Integer address, DecoderType decoderType, String commandStationId) {
    DecoderType dt;
    if (decoderType != null) {
      dt = decoderType;
    } else {
      dt = DecoderType.DCC;
    }

    Object[] args = new Object[]{address, dt.getDecoderType() + "%", commandStationId};

    LocomotiveBean loco = database.where("address=? and decoder_type like ? and command_station_id=?", args).first(LocomotiveBean.class);
    if (loco != null) {
      if (loco.getIcon() != null) {
        loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      }
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }
    return loco;
  }

  @Override
  public LocomotiveBean getLocomotive(Integer locUid, String commandStationId) {
    Object[] args = new Object[]{locUid, commandStationId};

    LocomotiveBean loco = database.where("uid=? and command_station_id=?", args).first(LocomotiveBean.class);
    if (loco != null) {
      if (loco.getIcon() != null) {
        loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      }
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }
    return loco;
  }

  @Override
  public LocomotiveBean getLocomotiveById(Long id, String commandStationId) {
    Object[] args = new Object[]{id, commandStationId};
    LocomotiveBean loco = database.where("id=? and command_station_id=?", args).first(LocomotiveBean.class);
    if (loco != null) {
      if (loco.getIcon() != null) {
        loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      }
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }
    return loco;
  }

  @Override
  public LocomotiveBean getLocomotive(Long id) {
    LocomotiveBean loco = database.where("id=?", id).first(LocomotiveBean.class);
    if (loco != null) {
      loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }
    return loco;
  }

  @Override
  public boolean isOnTrack(LocomotiveBean locomotive) {
    if (locomotive != null && locomotive.getId() != null) {
      String sql = "select count(*) from blocks b where b.locomotive_id = ?";
      Long count = database.sql(sql, locomotive.getId()).first(Long.class);
      return count > 0;
    } else {
      return false;
    }
  }

  @Override
  public List<LocomotiveBean> getAllLocomotives() {
    List<LocomotiveBean> locos = database.orderBy("id").results(LocomotiveBean.class);

    for (LocomotiveBean loco : locos) {
      loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }

    return locos;
  }

  @Override
  public List<LocomotiveBean> getOnTrackLocomotives() {
    String query = "select distinct l.* from blocks b join locomotives l on b.locomotive_id = l.id";
    List<LocomotiveBean> locos = database.sql(query).orderBy("id").results(LocomotiveBean.class);

    for (LocomotiveBean loco : locos) {
      loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }

    return locos;
  }

  @Override
  public List<LocomotiveBean> getLocomotives(boolean show) {
    String commandStationId = getDefaultCommandStation().getId();
    return getLocomotivesByCommandStationId(commandStationId, show);
  }

  @Override
  public List<LocomotiveBean> getLocomotives() {
    String commandStationId = getDefaultCommandStation().getId();
    return getLocomotivesByCommandStationId(commandStationId);
  }

  @Override
  public List<LocomotiveBean> getLocomotivesByCommandStationId(String commandStationId) {
    List<LocomotiveBean> locos = database.where("command_station_id=?", commandStationId).orderBy("id").results(LocomotiveBean.class);

    for (LocomotiveBean loco : locos) {
      loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }

    return locos;
  }

  @Override
  public List<LocomotiveBean> getLocomotivesByCommandStationId(String commandStationId, Boolean show) {
    Object[] args = new Object[]{commandStationId, (show ? 1 : 0)};

    List<LocomotiveBean> locos = database.where("command_station_id=? and show=?", args).orderBy("id").results(LocomotiveBean.class);

    for (LocomotiveBean loco : locos) {
      loco.setLocIcon(getLocomotiveImage(loco.getIcon()));
      loco.addAllFunctions(getLocomotiveFunctions(loco));
    }

    return locos;
  }

  @Override
  public FunctionBean persist(FunctionBean functionBean) {
    if (functionBean.getId() == null) {
      // Might be a new refresh of an existing function so let try to find it
      FunctionBean dbFb = getLocomotiveFunction(functionBean.getLocomotiveId(), functionBean.getNumber());
      if (dbFb != null) {
        functionBean.setId(dbFb.getId());
      }
    }
    try {
      FunctionBean prev = database.where("id=?", functionBean.getId()).first(FunctionBean.class);
      if (prev != null) {
        database.update(functionBean);
      } else {
        database.insert(functionBean);
      }
      changeSupport.firePropertyChange("data.function", prev, functionBean);
    } catch (DbException dbe) {
      Logger.error("Error: " + dbe.getMessage());
      Logger.debug("SQL: " + dbe.getSql());
    }
    return functionBean;
  }

  private List<FunctionBean> persistFunctionBeans(List<FunctionBean> functionsBeans, Long locoMotiveId) {
    List<FunctionBean> functions = new LinkedList<>();
    for (FunctionBean fb : functionsBeans) {
      fb.setLocomotiveId(locoMotiveId);
      fb = persist(fb);
      functions.add(fb);
    }
    return functions;
  }

  @Override
  public synchronized LocomotiveBean persist(LocomotiveBean locomotive) {
    try {
      LocomotiveBean prev = database.where("id=?", locomotive.getId()).first(LocomotiveBean.class);
      if (prev != null) {
        database.update(locomotive);
      } else {
        database.sql("delete from locomotive_functions where locomotive_id =?", locomotive.getId()).execute();
        database.insert(locomotive);
      }
      changeSupport.firePropertyChange("data.locomotive", prev, locomotive);
    } catch (Exception e) {
      Logger.error(e);
    }

    List<FunctionBean> functions = new LinkedList<>();
    functions.addAll(locomotive.getFunctions().values());

    persistFunctionBeans(functions, locomotive.getId());
    locomotive.setFunctions(functions);

    return locomotive;
  }

  @Override
  public synchronized void remove(LocomotiveBean locomotive) {
    if (locomotive != null && locomotive.getId() != null) {
      // First remove the functions
      database.sql("delete from locomotive_functions where locomotive_id =?", locomotive.getId()).execute();

      int rows = database.delete(locomotive).getRowsAffected();
      Logger.trace(rows + " rows deleted");
      changeSupport.firePropertyChange("data.locomotive.deleted", locomotive, null);
    }
  }

  @Override
  public ImageIcon getLocomotiveImage(String imageName) {
    if (!imageCache.containsKey(imageName)) {
      // Try to load the image from the file cache
      Image image = readImage(imageName, false);
      if (image != null) {
        int size = 100;
        float aspect = (float) image.getHeight(null) / (float) image.getWidth(null);
        imageCache.put(imageName, image.getScaledInstance(size, (int) (size * aspect), Image.SCALE_SMOOTH));
      }
    }
    Image img = imageCache.get(imageName);
    if (img != null) {
      return new ImageIcon(img);
    } else {
      return null;
    }
  }

  @Override
  public ImageIcon getFunctionImage(String imageName) {
    if (!functionImageCache.containsKey(imageName)) {
      // Try to load the image from the file cache
      Image image = readImage(imageName, true);
      if (image != null) {
        int size = 30;
        float aspect = (float) image.getHeight(null) / (float) image.getWidth(null);
        functionImageCache.put(imageName, image.getScaledInstance(size, (int) (size * aspect), Image.SCALE_SMOOTH));
      }
    }
    Image img = functionImageCache.get(imageName);
    if (img != null) {
      return new ImageIcon(img);
    } else {
      return null;
    }
  }

  @Override
  public Image readImage(String imageName, boolean function) {
    Image image = null;
    if (!nullFunctionImages.contains(imageName)) {
      if (imageName != null) {
        String path;
        if (imageName.contains(File.separator)) {
          //Contains path seperators so assume it is a manual selected image
          path = imageName;
        } else {
          //no path seperators so assume it is a synchonized command station icon
          if (getDefaultCommandStation() != null) {
            String shortName = getDefaultCommandStation().getShortName().toLowerCase();
            path = System.getProperty("user.home") + File.separator + "jcs" + File.separator + "cache" + File.separator + shortName + File.separator;
          } else {
            path = System.getProperty("user.home") + File.separator + "jcs" + File.separator + "cache" + File.separator;
          }
        }

        if (function) {
          if (!path.contains("/media/esu")) {
            path = path + "zfunctions" + File.separator;
          }
        }

        File imgFile;
        if (path.contains("/media/esu/")) {
          //local resourse 
          imgFile = null;
        } else if (path.contains(".")) {
          imgFile = new File(path);
        } else {
          imgFile = new File(path + imageName.toLowerCase() + ".png");
        }

        if (imgFile != null && imgFile.exists()) {
          try {
            image = ImageIO.read(imgFile);
          } catch (IOException e) {
            Logger.trace("Image file " + imageName + ".png does not exists");
          }
        } else {
          if (path.contains("/media")) {
            URL iconUrl = getClass().getResource(path);
            try {
              image = ImageIO.read(iconUrl);
            } catch (IOException | IllegalArgumentException e) {
              Logger.trace("Image URL " + path + " does not exists");
            }
          }
        }
      }

      if (image == null) {
        this.nullFunctionImages.add(imageName);
      }
    }
    return image;
  }

  @Override
  public List<AccessoryBean> getAccessories() {
    String commandStationId = getDefaultCommandStation().getId();
    return getAccessoriesByCommandStationId(commandStationId);
  }

  @Override
  public List<AccessoryBean> getAccessoriesByCommandStationId(String commandStationId) {
    List<AccessoryBean> accessories = database.where("command_station_id = ?", commandStationId).results(AccessoryBean.class);
    return accessories;
  }

  @Override
  public synchronized boolean hasRouteConflict(String candidateRouteId) {
    Object[] args = new Object[]{candidateRouteId, candidateRouteId};
    String sql = """
                 select count(*) 
                 from route_elements re 
                 where re.route_id = ? 
                 and re.tile_id in (select re.tile_id 
                                    from route_elements re 
                                    join routes r on re.route_id = r.id and r.locked = true 
                                    join tiles t on re.tile_id = t.id and t.tile_type <> 'Crossing' 
                                    where r.id <> ?)
                 """;

    Long count = database.sql(sql, args).first(Long.class);
    return count != null && count > 0;
  }

  @Override
  public synchronized boolean hasNextRouteConflict(String candidateRouteId) {
    Object[] args = new Object[]{candidateRouteId, candidateRouteId};
    String sql = """
                 select count(*)
                 from route_elements re 
                 join routes r on re.route_id = r.id
                 where re.route_id = ? 
                 and re.tile_id <> r.from_tile_id
                 and re.tile_id in (select re.tile_id 
                                    from route_elements re 
                                    join routes r on re.route_id = r.id and r.locked = true 
                                    join tiles t on re.tile_id = t.id and t.tile_type <> 'Crossing' 
                                    where r.id <> ?)
                 """;

    Long count = database.sql(sql, args).first(Long.class);
    return count != null && count > 0;
  }

  @Override
  public List<AccessoryBean> getTurnouts() {
    String typeClause = "%weiche";
    String typeClause2 = "%dkw_1antrieb";
    String csid = getDefaultCommandStation().getId();
    Object[] args = new Object[]{typeClause, csid};
    Object[] args2 = new Object[]{typeClause2, csid};
    List<AccessoryBean> turnouts = database.where("type like ? and command_station_id = ?", args).results(AccessoryBean.class);
    List<AccessoryBean> turnouts2 = database.where("type like ? and command_station_id = ?", args2).results(AccessoryBean.class);

    turnouts.addAll(turnouts2);

    return turnouts;
  }

  @Override
  public List<AccessoryBean> getSignals() {
    String typeClause = "%signal%";
    String csid = getDefaultCommandStation().getId();
    Object[] args = new Object[]{typeClause, csid};

    List<AccessoryBean> signals = database.where("type like ? and command_station_id = ?", args).results(AccessoryBean.class);
    return signals;
  }

  @Override
  public AccessoryBean getAccessory(String id) {
    AccessoryBean accessoryBean = database.where("id=?", id).first(AccessoryBean.class);
    return accessoryBean;
  }

  @Override
  public AccessoryBean getAccessoryByAddressAndCommandStationId(Integer address, String commandStationId) {
    String cid = commandStationId;
    if (cid == null) {
      cid = getDefaultCommandStation().getId();
    }

    Object[] args = new Object[]{address, cid};
    AccessoryBean accessoryBean = database.where("address=? and command_station_id=?", args).first(AccessoryBean.class);
    return accessoryBean;
  }

  @Override
  public AccessoryBean getAccessoryByAddress2AndCommandStationId(Integer address2, String commandStationId) {
    String cid = commandStationId;
    if (cid == null) {
      cid = getDefaultCommandStation().getId();
    }

    Object[] args = new Object[]{address2, cid};
    AccessoryBean accessoryBean = database.where("address2=? and command_station_id=?", args).first(AccessoryBean.class);
    return accessoryBean;
  }

  @Override
  public AccessoryBean getAccessoryByAddress(Integer address) {
    return getAccessoryByAddressAndCommandStationId(address, null);
  }

  @Override
  public synchronized AccessoryBean persist(AccessoryBean accessory) {
    AccessoryBean prev = database.where("id=?", accessory.getId()).first(AccessoryBean.class);
    if (prev != null) {
      database.update(accessory);
    } else {
      database.insert(accessory);
    }
    changeSupport.firePropertyChange("data.accessory", prev, accessory);
    return accessory;
  }

  @Override
  public synchronized void remove(AccessoryBean accessory) {
    // First ensure the linked tile records are decoupled
    database.sql("update tiles set sensor_id = null where accessory_id =?", accessory.getId()).execute();
    int rows = database.delete(accessory).getRowsAffected();
    Logger.trace(rows + " Accessories deleted");
    changeSupport.firePropertyChange("data.accessory.deleted", accessory, null);
  }

  private TileBean addReleatedObjects(TileBean tileBean, BlockBean blockBean) {
    if (tileBean != null) {
      if (tileBean.getAccessoryId() != null) {
        tileBean.setAccessoryBean(getAccessory(tileBean.getAccessoryId()));
      }

      if (tileBean.getSensorId() != null) {
        tileBean.setSensorBean(getSensor(tileBean.getSensorId()));
      }

      if (blockBean != null) {
        tileBean.setBlockBean(blockBean);
      } else {
        if (tileBean.getTileType() != null && TileBean.TileType.BLOCK == tileBean.getTileType()) {
          //Logger.trace("Look for blok " + tileBean.getId());
          tileBean.setBlockBean(getBlock(tileBean.getId()));
        }
      }
    }
    return tileBean;
  }

  private List<TileBean> addReleatedObjects(List<TileBean> tileBeans) {
    for (TileBean tileBean : tileBeans) {
      addReleatedObjects(tileBean, null);
    }
    return tileBeans;
  }

  @Override
  public List<TileBean> getTileBeans() {
    List<TileBean> tileBeans = database.results(TileBean.class);
    return addReleatedObjects(tileBeans);
  }

  @Override
  public List<TileBean> getTileBeansByTileType(TileBean.TileType tileType) {
    List<TileBean> tileBeans = database.where("tile_type = ?", tileType.getTileType()).results(TileBean.class);
    return addReleatedObjects(tileBeans);
  }

  @Override
  public TileBean getTileBean(String id) {
    TileBean tileBean = database.where("id=?", id).first(TileBean.class);
    return addReleatedObjects(tileBean, null);
  }

  private TileBean getTileBean(BlockBean blockBean) {
    TileBean tileBean = database.where("id=?", blockBean.getId()).first(TileBean.class);
    return addReleatedObjects(tileBean, blockBean);
  }

  @Override
  public TileBean getTileBean(Integer x, Integer y) {
    Object[] args = new Object[]{x, y};
    TileBean tileBean = database.where("x=? and y=?", args).first(TileBean.class);
    return addReleatedObjects(tileBean, null);
  }

  @Override
  public synchronized TileBean persist(TileBean tileBean) {
    if (tileBean == null) {
      return null;
    }

    if (tileBean.getId() != null) {
      TileBean prev = database.where("id=?", tileBean.getId()).first(TileBean.class);
      if (prev != null) {
        database.update(tileBean).getRowsAffected();
        //Logger.trace("Updated " + tileBean);
      } else {
        database.insert(tileBean);
      }
      changeSupport.firePropertyChange("data.tile", prev, tileBean);
    }

    if (tileBean.getBlockBean() != null) {
      persist(tileBean.getBlockBean());
    }

    return tileBean;
  }

  @Override
  public synchronized void remove(TileBean tileBean) {
    String tileId = tileBean.getId();
    List<RouteBean> routes;
    BlockBean block;
    int rows;
    Transaction transaction = database.startTransaction();
    // Norm's Transaction.close() commits. Roll back explicitly on any failure.
    try {
      routes = database.transaction(transaction).sql("""
              select r.* from routes r
              where r.from_tile_id = ? or r.to_tile_id = ?
                 or exists (select 1 from route_elements e where e.route_id = r.id and e.tile_id = ?)
              """, tileId, tileId, tileId).results(RouteBean.class);
      for (RouteBean route : routes) {
        database.transaction(transaction).sql("delete from route_elements where route_id = ?", route.getId()).execute();
        database.transaction(transaction).delete(route);
        route.setRouteElements(List.of());
      }

      block = database.transaction(transaction).where("tile_id = ?", tileId).first(BlockBean.class);
      if (block != null) {
        database.transaction(transaction).sql("delete from station_blocks where block_id = ?", block.getId()).execute();
        database.transaction(transaction).delete(block);
      }
      rows = database.transaction(transaction).delete(tileBean).getRowsAffected();
    } catch (RuntimeException | Error failure) {
      try {
        transaction.rollback();
      } catch (RuntimeException rollbackFailure) {
        failure.addSuppressed(rollbackFailure);
      }
      throw failure;
    }
    transaction.commit();

    for (RouteBean route : routes) {
      notifyTileDeletion("data.route.deleted", route);
    }
    if (block != null) {
      notifyTileDeletion("data.block.deleted", block);
    }
    if (rows > 0) {
      Logger.trace("Deleted tile {} and {} affected routes", tileId, routes.size());
      notifyTileDeletion("data.tile.deleted", tileBean);
    }
  }

  private void notifyTileDeletion(String property, Object previous) {
    try {
      changeSupport.firePropertyChange(property, previous, null);
    } catch (RuntimeException ex) {
      Logger.error(ex, "Listener failed after committed tile deletion: {}", property);
    }
  }

  @Override
  public synchronized List<TileBean> persist(List<TileBean> tiles) {
    List<TileBean> dbTiles = getTileBeans();
    Set<String> newTileIds = new HashSet<>();
    for (TileBean tb : tiles) {
      newTileIds.add(tb.getId());
    }

    //Build a list of tiles which are not in the toPersistTiles
    List<TileBean> tilesToRemove = new ArrayList<>();
    for (TileBean tb : dbTiles) {
      if (!newTileIds.contains(tb.getId())) {
        tilesToRemove.add(tb);
      }
    }
    //Tiles need to be removed so clear all routes
    if (!tilesToRemove.isEmpty()) {
      removeAllRoutes();
    }

    for (TileBean tb : tilesToRemove) {
      remove(tb);
    }

    for (TileBean tb : tiles) {
      persist(tb);
    }
    return tiles;
  }

  private RouteElementBean addRelatedObjects(RouteElementBean routeElementBean) {
    if (routeElementBean.getTileId() != null) {
      routeElementBean.setTileBean(getTileBean(routeElementBean.getTileId()));
    }

    return routeElementBean;
  }

  private List<RouteElementBean> getRouteElements(String routeId) {
    List<RouteElementBean> routeElements = database.where("route_id=?", routeId).orderBy("order_seq").results(RouteElementBean.class);
    //is the tile needed inside the route element?
    for (RouteElementBean reb : routeElements) {
      addRelatedObjects(reb);
    }

    return routeElements;
  }

  private RouteElementBean persist(RouteElementBean routeElement) {
    RouteElementBean prev = database.where("id=?", routeElement.getId()).first(RouteElementBean.class);
    if (prev != null) {
      database.update(routeElement);
    } else {
      database.insert(routeElement);
    }
    return routeElement;
  }

  @Override
  public List<RouteBean> getRoutes() {
    List<RouteBean> routes = database.results(RouteBean.class);

    for (RouteBean r : routes) {
      List<RouteElementBean> routeElements = getRouteElements(r.getId());
      r.setRouteElements(routeElements);
    }
    return routes;
  }

  @Override
  public RouteBean getRoute(String id) {
    RouteBean route = database.where("id = ?", id).first(RouteBean.class);
    if (route != null) {
      List<RouteElementBean> routeElements = getRouteElements(route.getId());
      route.setRouteElements(routeElements);
    }
    return route;
  }

  @Override
  public RouteBean getRoute(String fromTileId, String fromSuffix, String toTileId, String toSuffix) {
    Object[] args = new Object[]{fromTileId, fromSuffix, toTileId, toSuffix};
    RouteBean route = database.where("from_tile_id = ? and from_suffix = ? and to_tile_id = ? and to_suffix = ?", args).first(RouteBean.class);

    if (route != null) {
      List<RouteElementBean> routeElements = getRouteElements(route.getId());
      route.setRouteElements(routeElements);
    }
    return route;
  }

  @Override
  public synchronized List<RouteBean> getRoutes(String fromTileId, String fromSuffix) {
    Object[] args = new Object[]{fromTileId, fromSuffix};
    List<RouteBean> routes = database.where("from_tile_id = ? and from_suffix = ? and locked = false and not (allow_non_commuter_only = false and allow_commuter_only = false)", args).results(RouteBean.class);

    List<RouteBean> filtered = new ArrayList<>();

    for (RouteBean r : routes) {
      BlockBean dest = getBlockByTileId(r.getToTileId());
      if (dest != null) {
        if (BlockBean.BlockState.FREE == dest.getBlockState()) {
          List<RouteElementBean> routeElements = getRouteElements(r.getId());
          r.setRouteElements(routeElements);
          filtered.add(r);
        } else {
          Logger.trace("Skip " + r.getId() + " dest status: " + dest.getStatus());
        }
      }
    }
    return filtered;
  }

  @Override
  public synchronized RouteBean persistRouteOnly(RouteBean route) {
    RouteBean prev = database.where("id=?", route.getId()).first(RouteBean.class);
    if (prev != null) {
      database.update(route);
      changeSupport.firePropertyChange("data.route", prev, route);
    } else {
      Logger.warn("Can't Update Route {} Not found in database!", route);
    }

    return route;
  }

  @Override
  public synchronized RouteBean persist(RouteBean route) {
    RouteBean prev = database.where("id=?", route.getId()).first(RouteBean.class);
    if (prev != null) {
      database.update(route);
    } else {
      database.insert(route);
    }

    if (route.getRouteElements() != null && !route.getRouteElements().isEmpty()) {
      database.sql("delete from route_elements where route_id =?", route.getId()).execute();

      List<RouteElementBean> rbl = route.getRouteElements();
      List<RouteElementBean> rblr = new LinkedList<>();

      for (RouteElementBean rb : rbl) {
        rb.setRouteId(route.getId());
        // Reset the id
        rb.setId(null);
        rb = persist(rb);
        rblr.add(rb);
      }
      route.setRouteElements(rblr);
    }
    changeSupport.firePropertyChange("data.route", prev, route);
    return route;
  }

  @Override
  public synchronized void remove(RouteBean route) {
    if (route.getRouteElements() != null && !route.getRouteElements().isEmpty()) {
      // remove all
      database.sql("delete from route_elements where route_id =?", route.getId()).execute();
    }

    int rows = database.delete(route).getRowsAffected();
    Logger.trace(rows + " rows deleted");
    changeSupport.firePropertyChange("data.route.deleted", route, null);
  }

  public synchronized void removeAllRoutes() {
    database.sql("delete from route_elements").execute();
    int rows = database.sql("delete from routes").execute().getRowsAffected();
    Logger.trace("Deleted " + rows + " routes");
    changeSupport.firePropertyChange("data.routes.deleted", null, null);
  }

  protected void setJCSPropertiesAsSystemProperties() {
    List<JCSPropertyBean> props = getProperties();
    props.forEach(p -> {
      System.setProperty(p.getKey(), p.getValue());
    });
  }

  @Override
  public BlockBean getBlockByLocomotiveId(Long locomotiveId) {
    Object[] args = new Object[]{locomotiveId};
    BlockBean block = database.where("locomotive_id = ?", args).first(BlockBean.class);
    return addReleatedObjects(block);
  }

  @Override
  public List<BlockBean> getBlocks() {
    List<BlockBean> blocks = database.results(BlockBean.class);
    return addBlockReleatedObjects(blocks);
  }

  @Override
  public List<BlockBean> getNonStationBlocks() {
    String sql = """
                 select b.* 
                 from blocks b 
                 left join station_blocks sb on b.id = sb.block_id 
                 where sb.block_id is null
                 """;

    List<BlockBean> blocks = database.sql(sql).results(BlockBean.class);
    return addBlockReleatedObjects(blocks);
  }

  @Override
  public List<BlockBean> getStationBlocks(StationBean stationBean) {
    String sql = """
                 select b.* 
                 from blocks b 
                 join station_blocks sb on b.id = sb.block_id 
                 where sb.station_id = ?
                 """;
    List<BlockBean> blocks = database.sql(sql, stationBean.getId()).results(BlockBean.class);
    return addBlockReleatedObjects(blocks);
  }

  @Override
  public Long getLocomotiveCount(StationBean stationBean) {
    String sql = """
                 select count(*)
                 from stations s
                 join station_blocks sb on s.id = sb.station_id
                 join blocks b on sb.block_id = b.id and b.locomotive_id is not null and b.status = 'Occupied'
                 where s.id = ?
                 """;

    return database.sql(sql, stationBean.getId()).first(Long.class);
  }

  @Override
  public Long getFirstLocomotiveId(StationBean stationBean) {
    String sql = """
                 with stations_locomotives as (
                 select sb.station_id
                 , sb.block_id
                 , b.locomotive_id
                 , s.min_locs
                 , sb.last_updated
                 , count(distinct b.locomotive_id) over (partition by sb.station_id) as loc_count
                 , row_number() over (partition by sb.station_id order by sb.last_updated asc) as rn
                 from station_blocks sb
                 join stations s on sb.station_id = s.id
                 join blocks b on sb.block_id = b.id and b.locomotive_id is not null and b.status = 'Occupied'
                 where s.id = ?
                 group by sb.station_id
                 , sb.block_id
                 , b.locomotive_id
                 , s.min_locs)
                 select locomotive_id 
                 from stations_locomotives
                 where rn = 1 
                 """;

    Long locomotiveId = database.sql(sql, stationBean.getId()).first(Long.class);
    return locomotiveId;
  }

  @Override
  public Integer getAverageAccessorySwitchTime() {
    Double ast = database.sql("select ceil(avg(a.switch_time)) from accessories").first(Double.class);
    if (ast != null) {
      return ast.intValue();
    } else {
      return 0;
    }
  }

  @Override
  public Integer getAverageAccessorySwitchTime(RouteBean routeBean) {
    if (routeBean != null) {
      String sql = """
                   select ceil(avg(a.switch_time)) 
                   from routes r 
                   join route_elements re on r.id = re.route_id and re.accessory_value is not null 
                   join tiles t on re.tile_id = t.id 
                   join accessories a on t.accessory_id = a.id 
                   where r.id  = ?    
                   """;
      Double ast = database.sql(sql, routeBean.getId()).first(Double.class);
      if (ast != null) {
        return ast.intValue();
      } else {
        return 0;
      }
    } else {
      return getAverageAccessorySwitchTime();
    }
  }

  @Override
  public Long getGhostBlockCount() {
    return database.sql("select count(*) from blocks b where b.status = 'Ghost'").first(Long.class);
  }

  private List<BlockBean> addBlockReleatedObjects(List<BlockBean> blockBeans) {
    for (BlockBean bb : blockBeans) {
      addReleatedObjects(bb);
    }
    return blockBeans;
  }

  private BlockBean addReleatedObjects(BlockBean blockBean) {
    if (blockBean != null) {
      if (blockBean.getLocomotiveId() != null) {
        blockBean.setLocomotive(getLocomotive(blockBean.getLocomotiveId()));
      }

      if (blockBean.getPlusSensorId() != null) {
        blockBean.setPlusSensorBean(getSensor(blockBean.getPlusSensorId()));
      }

      if (blockBean.getMinSensorId() != null) {
        blockBean.setMinSensorBean(getSensor(blockBean.getMinSensorId()));
      }

      if (blockBean.getPlusSignalId() != null) {
        blockBean.setPlusSignal(getAccessory(blockBean.getPlusSignalId()));
      }

      if (blockBean.getMinSignalId() != null) {
        blockBean.setMinSignal(getAccessory(blockBean.getMinSignalId()));
      }

      if (blockBean.getTileId() != null && blockBean.getTileBean() == null) {
        blockBean.setTile(this.getTileBean(blockBean));
      }
    }
    return blockBean;
  }

  /**
   * @param id
   * @return
   */
  @Override
  public BlockBean getBlock(String id) {
    BlockBean block = database.where("id = ?", id).first(BlockBean.class);
    return addReleatedObjects(block);
  }

  @Override
  public BlockBean getBlockByTileId(String tileId) {
    BlockBean block = database.where("tile_id = ?", tileId).first(BlockBean.class);

    return addReleatedObjects(block);
  }

  @Override
  public synchronized BlockBean persist(BlockBean block) {
    if (block != null && block.getId() == null && block.getTileId() != null) {
      BlockBean bb = getBlockByTileId(block.getTileId());
      if (bb != null) {
        block.setId(bb.getId());
      }
    }

    BlockBean prev = null;
    if (block != null && block.getId() != null) {
      prev = database.where("id=?", block.getId()).first(BlockBean.class);
      if (prev != null) {
        database.update(block);
      } else {
        database.insert(block);
      }
    } else {
      database.insert(block);
    }

    changeSupport.firePropertyChange("data.block", prev, block);
    return block;
  }

  @Override
  public synchronized void remove(BlockBean block) {
    int rows = database.sql("delete from station_blocks where block_id =?", block.getId()).execute().getRowsAffected();
    Logger.trace("Deleted " + rows + " StationBlocks");
    rows = database.delete(block).getRowsAffected();
    Logger.trace("Deleted " + rows + " blocks");
    changeSupport.firePropertyChange("data.block.deleted", block, null);
  }

  @Override
  public synchronized void removeAllBlocks() {
    int rows = database.sql("delete from station_blocks").execute().getRowsAffected();
    Logger.trace("Deleted " + rows + " StationBlocks");
    rows = database.sql("delete from blocks").execute().getRowsAffected();
    Logger.trace("Deleted " + rows + " blocks");
    changeSupport.firePropertyChange("data.block.deleted", null, null);
  }

  @Override
  public List<CommandStationBean> getCommandStations() {
    List<CommandStationBean> commandStationBeans = database.results(CommandStationBean.class);
    return commandStationBeans;
  }

  @Override
  public CommandStationBean getCommandStation(String id) {
    return database.where("id=?", id).first(CommandStationBean.class);
  }

  @Override
  public CommandStationBean getDefaultCommandStation() {
    return database.where("default_cs=true").first(CommandStationBean.class);
  }

  @Override
  public CommandStationBean getEnabledFeedbackProvider() {
    return database.where("default_cs=false and supports_feedback=true and supports_decoder_control=false and enabled=true").first(CommandStationBean.class);
  }

  @Override
  public synchronized CommandStationBean persist(CommandStationBean commandStationBean) {
    CommandStationBean prev = database.where("id=?", commandStationBean.getId()).first(CommandStationBean.class);
    if (prev != null) {
      database.update(commandStationBean);
    } else {
      Logger.warn("Can't Create CommandStation " + commandStationBean);
    }
    changeSupport.firePropertyChange("data.commandStation", prev, commandStationBean);
    return commandStationBean;
  }

  @Override
  public synchronized CommandStationBean changeDefaultCommandStation(CommandStationBean newDefaultCommandStationBean) {
    CommandStationBean prev = getDefaultCommandStation();
    Object[] args = new Object[]{newDefaultCommandStationBean.getId(), newDefaultCommandStationBean.getId()};
    database.sql("update command_stations set default_cs = case when id = ? then true else false end, enabled = case when id = ? then true else false end", args).execute();

    changeSupport.firePropertyChange("data.commandStation", prev, newDefaultCommandStationBean);
    return newDefaultCommandStationBean;
  }

  StationBean addReleatedObjects(StationBean stationBean) {
    List<StationBlockBean> stationBlockBeans = database.where("station_id=?", stationBean.getId()).results(StationBlockBean.class);
    for (StationBlockBean sbb : stationBlockBeans) {
      sbb.setStation(stationBean);
      sbb.setBlock(getBlock(sbb.getBlockId()));
    }
    stationBean.setBlocks(stationBlockBeans);
    return stationBean;
  }

  @Override
  public List<StationBean> getStations() {
    List<StationBean> stationBeans = database.results(StationBean.class);
    for (StationBean sb : stationBeans) {
      addReleatedObjects(sb);
    }
    return stationBeans;
  }

  @Override
  public StationBean getStation(String id) {
    StationBean sb = database.where("id=?", id).first(StationBean.class);
    if (sb != null) {
      return addReleatedObjects(sb);
    } else {
      return null;
    }
  }

  @Override
  public StationBean getStation(BlockBean blockBean) {
    StationBean sb = database.sql("select s.* from stations s join station_blocks sb on s.id = sb.station_id where sb.block_id = ?", blockBean.getId()).first(StationBean.class);
    if (sb != null) {
      return addReleatedObjects(sb);
    } else {
      return null;
    }
  }

  StationBlockBean getStationBlock(String id) {
    StationBlockBean sbb = database.where("id=?", id).first(StationBlockBean.class);
    return sbb;
  }

  @Override
  public StationBean persist(StationBean station) {
    StationBean dsb = getStation(station.getId());
    if (dsb != null) {
      database.update(station);
    } else {
      database.insert(station);
    }
    List<StationBlockBean> currentStationBlockBeans = database.where("station_id=?", station.getId()).results(StationBlockBean.class);

    List<StationBlockBean> updatedStationBlockBeans = station.getBlocks();

    for (StationBlockBean sbb : currentStationBlockBeans) {
      if (!updatedStationBlockBeans.contains(sbb)) {
        int rows = database.delete(sbb).getRowsAffected();
        Logger.trace("Deleted " + rows + " stationBlock(s)");
      }
    }

    for (StationBlockBean sbb : updatedStationBlockBeans) {
      StationBlockBean dsbb = getStationBlock(sbb.getId());
      if (dsbb != null) {
        database.update(sbb);
      } else {
        database.insert(sbb);
      }
    }

    return station;
  }

  @Override
  public void remove(StationBean station) {
    int rows = database.sql("delete from station_blocks where station_id =?", station.getId()).execute().getRowsAffected();
    Logger.trace("Deleted " + rows + " StationBlocks");
    rows = database.delete(station).getRowsAffected();
    Logger.trace("Deleted " + rows + " station(s)");
    changeSupport.firePropertyChange("data.station.deleted", station, null);
  }

}
