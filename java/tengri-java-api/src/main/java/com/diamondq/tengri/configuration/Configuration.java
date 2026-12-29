package com.diamondq.tengri.configuration;

/**
 * The interface Configuration (ES-D7).
 */
@com.diamondq.tengri.Contract("Configuration")
public interface Configuration {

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
