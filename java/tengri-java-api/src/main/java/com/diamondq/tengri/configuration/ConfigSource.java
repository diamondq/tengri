package com.diamondq.tengri.configuration;

/**
 * The contract ConfigSource (ES-D7).
 */
@com.diamondq.tengri.Contract("ConfigSource")
public interface ConfigSource {

  /**
   * The method lookup.
   *
   * @param requester required
   * @param entries required
   * @return the result
   */
  @com.diamondq.tengri.ContractMethod("lookup")
  java.util.Map<java.lang.String, java.lang.String> lookup(Requester requester, java.util.List<ConfigEntryDescription> entries);
}
