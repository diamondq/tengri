package com.diamondq.tengri;

/**
 * Whether {@link ComponentFinder#get(String, StartPolicy)} may start an instance (EO-D18 point 2, JH-D20 point 2).
 */
public enum StartPolicy {

  /** Returns the first running match, or none. Nothing is started. */
  NEVER,

  /** Starts a new instance of the first component whose capability values match, even if instances run. */
  ALWAYS,

  /** Returns the first running match, or else behaves as {@link #ALWAYS}. */
  IF_NONE
}
