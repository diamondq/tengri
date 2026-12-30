package com.diamondq.tengri.schema.generator.model;

import java.util.List;

/**
 * One entry of the <code>imports:</code> map of a schema (ES-D29 point 1).
 *
 * @param contractId the id of the imported contract, the key of the entry (ES-D30)
 * @param alias the alias, or null when the entry has none
 * @param names the type and error names that the entry lists, in the order written; empty when the key stands alone
 * @param position where it was read
 */
public record ImportDecl(String contractId, String alias, List<String> names, Position position) {

  public ImportDecl {
    names = List.copyOf(names);
  }

  /**
   * The short name of the imported contract: the part of its id after the last period, which is the contract name.
   *
   * @return the short name
   */
  public String shortName() {
    return contractId.substring(contractId.lastIndexOf('.') + 1);
  }

  /**
   * The qualifier with which the schema writes a name of the imported contract: the alias, or the short name
   * (ES-D29 point 2).
   *
   * @return the qualifier
   */
  public String qualifier() {
    return alias != null ? alias : shortName();
  }

  /**
   * Whether the qualifier names this import.
   *
   * @param candidate the qualifier as written
   * @return true if it is the qualifier of this import
   */
  public boolean isQualifier(String candidate) {
    return qualifier().equals(candidate);
  }

  /**
   * Whether the entry lists names; an entry with no names stands for qualified names and <code>instance(...)</code>.
   *
   * @return true if it lists names
   */
  public boolean listsNames() {
    return !names.isEmpty();
  }
}
