// 試験用の小さな org.json（パソコンの Java でお天気アプリの判定を動かすためだけに使う。アプリには入らない）
//  Maven Central から本物を取ろうとしたら、GitHub の試験の場所の IP が回数制限（429）で断られたため（2026-12-10）、自分で書いた。
//  Android の org.json と同じ動きにしてある所：optString は値が null なら "null"、無いキーなら ""／optDouble は数か数の文字なら値、ほかは NaN
package org.json;
public class JSONException extends RuntimeException { public JSONException(String s){super(s);} }
