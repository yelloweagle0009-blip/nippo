// 試験用の小さな org.json（パソコンの Java でお天気アプリの判定を動かすためだけに使う。アプリには入らない）
//  Maven Central から本物を取ろうとしたら、GitHub の試験の場所の IP が回数制限（429）で断られたため（2026-12-10）、自分で書いた。
//  Android の org.json と同じ動きにしてある所：optString は値が null なら "null"、無いキーなら ""／optDouble は数か数の文字なら値、ほかは NaN
package org.json;
import java.util.*;
class P { String s; int i; P(String s){this.s=s;}
  void ws(){ while(i<s.length()&&Character.isWhitespace(s.charAt(i))) i++; }
  Object val(){ ws(); char c=s.charAt(i);
    if(c=='{'){ i++; JSONObject o=new JSONObject(); ws(); if(s.charAt(i)=='}'){i++;return o;}
      while(true){ ws(); String k=(String)val(); ws(); i++; Object v=val(); o.m.put(k,v); ws(); char d=s.charAt(i++); if(d=='}')return o; } }
    if(c=='['){ i++; JSONArray a=new JSONArray(); ws(); if(s.charAt(i)==']'){i++;return a;}
      while(true){ Object v=val(); a.l.add(v); ws(); char d=s.charAt(i++); if(d==']')return a; } }
    if(c=='"'){ i++; StringBuilder b=new StringBuilder(); while(true){ char d=s.charAt(i++); if(d=='"')break; if(d=='\\'){ char e=s.charAt(i++); switch(e){case 'n':b.append('\n');break;case 't':b.append('\t');break;case 'u':b.append((char)Integer.parseInt(s.substring(i,i+4),16));i+=4;break;default:b.append(e);} } else b.append(d);} return b.toString(); }
    if(s.startsWith("null",i)){i+=4;return JSONObject.NULL;} if(s.startsWith("true",i)){i+=4;return true;} if(s.startsWith("false",i)){i+=4;return false;}
    int st=i; while(i<s.length()&&"+-0123456789.eE".indexOf(s.charAt(i))>=0)i++; String n=s.substring(st,i);
    if(n.contains(".")||n.contains("e")||n.contains("E")) return Double.parseDouble(n); return Long.parseLong(n); }
}
