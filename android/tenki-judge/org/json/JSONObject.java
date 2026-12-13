// 試験用の小さな org.json（パソコンの Java でお天気アプリの判定を動かすためだけに使う。アプリには入らない）
//  Maven Central から本物を取ろうとしたら、GitHub の試験の場所の IP が回数制限（429）で断られたため（2026-12-10）、自分で書いた。
//  Android の org.json と同じ動きにしてある所：optString は値が null なら "null"、無いキーなら ""／optDouble は数か数の文字なら値、ほかは NaN
package org.json;
import java.util.*;
public class JSONObject { public static final Object NULL=new Object(){public String toString(){return "null";}};
  LinkedHashMap<String,Object> m=new LinkedHashMap<>();
  public JSONObject(){} public JSONObject(String s){ JSONObject o=(JSONObject)new P(s).val(); m=o.m; }
  public boolean has(String k){return m.containsKey(k);}
  public Object opt(String k){return m.get(k);}
  public JSONObject getJSONObject(String k){Object o=m.get(k); if(!(o instanceof JSONObject))throw new JSONException("no obj "+k); return (JSONObject)o;}
  public JSONArray getJSONArray(String k){Object o=m.get(k); if(!(o instanceof JSONArray))throw new JSONException("no arr "+k); return (JSONArray)o;}
  public JSONObject optJSONObject(String k){Object o=m.get(k); return o instanceof JSONObject?(JSONObject)o:null;}
  public JSONArray optJSONArray(String k){Object o=m.get(k); return o instanceof JSONArray?(JSONArray)o:null;}
  public String getString(String k){Object o=m.get(k); if(o==null)throw new JSONException("no "+k); return o.toString();}
  public String optString(String k){Object o=m.get(k); return o==null?"":o.toString();}
  public long optLong(String k){Object o=m.get(k); if(o instanceof Number)return ((Number)o).longValue(); try{return Long.parseLong(o.toString());}catch(Exception e){return 0;}}
  public int getInt(String k){return ((Number)m.get(k)).intValue();}
  public int optInt(String k){return optInt(k,0);}
  public int optInt(String k,int d){Object o=m.get(k); if(o instanceof Number)return ((Number)o).intValue(); try{return Integer.parseInt(o.toString());}catch(Exception e){return d;}}
  public double optDouble(String k){Object o=m.get(k); if(o instanceof Number)return ((Number)o).doubleValue(); try{return Double.parseDouble(o.toString());}catch(Exception e){return Double.NaN;}}
  public Iterator<String> keys(){return m.keySet().iterator();}
  public JSONObject put(String k,Object v){m.put(k,v);return this;}
}
