// 試験用の小さな org.json（パソコンの Java でお天気アプリの判定を動かすためだけに使う。アプリには入らない）
//  Maven Central から本物を取ろうとしたら、GitHub の試験の場所の IP が回数制限（429）で断られたため（2026-12-10）、自分で書いた。
//  Android の org.json と同じ動きにしてある所：optString は値が null なら "null"、無いキーなら ""／optDouble は数か数の文字なら値、ほかは NaN
package org.json;
import java.util.*;
public class JSONArray { ArrayList<Object> l=new ArrayList<>();
  public JSONArray(){} public JSONArray(String s){ JSONArray a=(JSONArray)new P(s).val(); l=a.l; }
  public int length(){return l.size();}
  public JSONObject getJSONObject(int i){return (JSONObject)l.get(i);}
  public JSONArray optJSONArray(int i){Object o=i<l.size()?l.get(i):null; return o instanceof JSONArray?(JSONArray)o:null;}
  public String getString(int i){return l.get(i).toString();}
  public int getInt(int i){return ((Number)l.get(i)).intValue();}
  public boolean isNull(int i){return i>=l.size()||l.get(i)==JSONObject.NULL||l.get(i)==null;}
  public double optDouble(int i){Object o=i<l.size()?l.get(i):null; if(o instanceof Number)return ((Number)o).doubleValue(); if(o instanceof String)try{return Double.parseDouble((String)o);}catch(Exception e){} return Double.NaN;}
  public JSONArray put(Object o){l.add(o);return this;}
  public String optString(int i,String d){Object o=i<l.size()?l.get(i):null; return o==null||o==JSONObject.NULL?d:o.toString();}
  public JSONObject optJSONObject(int i){Object o=i<l.size()?l.get(i):null; return o instanceof JSONObject?(JSONObject)o:null;}
}
