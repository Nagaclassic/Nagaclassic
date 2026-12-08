/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
package server;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import tools.DatabaseConnection;

/**
 * Loads NPC shop catalogs from the shops/shopitems MySQL tables (MoopleDEV MapleShopFactory).
 */
public final class MapleShopFactory {

    private static final Logger LOG = Logger.getLogger(MapleShopFactory.class.getName());
    private static final MapleShopFactory INSTANCE = new MapleShopFactory();

    private final Map<Integer, MapleShop> shopsById = new ConcurrentHashMap<>();

    private MapleShopFactory() {
    }

    public static MapleShopFactory getInstance() {
        return INSTANCE;
    }

    public MapleShop getShop(int shopId) {
        MapleShop cached = shopsById.get(shopId);
        if (cached != null) {
            return cached;
        }
        MapleShop loaded = loadFromDatabase(shopId);
        if (loaded != null) {
            shopsById.put(shopId, loaded);
        }
        return loaded;
    }

    public void clear() {
        shopsById.clear();
    }

    private MapleShop loadFromDatabase(int shopId) {
        try (Connection c = DatabaseConnection.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT shopid, npcid FROM shops WHERE shopid = ?")) {
            ps.setInt(1, shopId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                int npcId = rs.getInt(2);
                List<MapleShopItem> items = new ArrayList<>();
                try (PreparedStatement ips = c.prepareStatement(
                        "SELECT itemid, price, position, reqitem, reqitemq, citizenship_discount, citizenship_town, citizenship_grade FROM shopitems WHERE shopid = ? ORDER BY position ASC, shopitemid ASC")) {
                    ips.setInt(1, shopId);
                    try (ResultSet irs = ips.executeQuery()) {
                        while (irs.next()) {
                            items.add(new MapleShopItem(
                                    shopId,
                                    irs.getInt(1),
                                    irs.getInt(2),
                                    irs.getInt(3),
                                    irs.getInt(4),
                                    irs.getInt(5),
                                    irs.getInt(6),
                                    irs.getInt(7),
                                    irs.getInt(8)));
                        }
                    }
                }
                return new MapleShop(shopId, npcId, items);
            }
        } catch (SQLException ex) {
            LOG.log(Level.WARNING, "Failed loading NPC shop " + shopId + " from database", ex);
            return null;
        }
    }
}
