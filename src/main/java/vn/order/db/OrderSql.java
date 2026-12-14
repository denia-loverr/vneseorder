package vn.order.db;

import java.sql.*;
import java.util.*;
import java.util.function.Consumer;

public final class OrderSql {
    private OrderSql() {}
    public static boolean reserve(Connection c,long order,long amount,long now) throws SQLException {
        if(amount<=0)return false;
        try(var q=c.prepareStatement("UPDATE orders SET completed=CASE WHEN delivered_amount+?=total_amount THEN 1 ELSE 0 END, delivered_amount=delivered_amount+? WHERE id=? AND completed=0 AND expires_at>? AND delete_at>? AND total_amount-delivered_amount>=?")){
            q.setLong(1,amount);q.setLong(2,amount);q.setLong(3,order);q.setLong(4,now);q.setLong(5,now);q.setLong(6,amount);
            return q.executeUpdate()==1;
        }
    }
    public static List<String> take(Connection c,long order,UUID owner,List<Long> ids) throws SQLException {
        return take(c,order,owner,ids,null);
    }
    public static List<String> take(Connection c,long order,UUID owner,List<Long> ids,Payout payout) throws SQLException {
        return take(c, order, owner, ids, payout, items -> {});
    }

    public static List<String> take(Connection c, long order, UUID owner, List<Long> ids, Payout payout,
                                    Consumer<List<String>> validate) throws SQLException {
        if(payout!=null && (!owner.equals(payout.owner())||order!=payout.order()))throw new IllegalArgumentException();
        if(ids.isEmpty())return List.of();
        c.setAutoCommit(false);
        try(var select=c.prepareStatement("SELECT i.item_base64 FROM order_items i JOIN orders o ON o.id=i.order_id WHERE i.id=? AND i.order_id=? AND o.owner_uuid=? AND o.delete_at>?");
            var delete=c.prepareStatement("DELETE FROM order_items WHERE id=? AND order_id=?")){
            var result=new ArrayList<String>();
            for(long id:ids){
                select.setLong(1,id);select.setLong(2,order);select.setString(3,owner.toString());select.setLong(4,System.currentTimeMillis());
                try(var r=select.executeQuery()){
                    if(!r.next()){c.rollback();return List.of();}
                    result.add(r.getString(1));
                }
                delete.setLong(1,id);delete.setLong(2,order);
                if(delete.executeUpdate()!=1){c.rollback();return List.of();}
            }
            validate.accept(result);
            if(payout!=null)payout.enqueue(c,System.currentTimeMillis());
            c.commit();return result;
        } catch (SQLException | RuntimeException error) {
            try { c.rollback(); }
            catch (SQLException rollback) { error.addSuppressed(rollback); }
            throw error;
        }
    }
}
