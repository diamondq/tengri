package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.Contract;
import com.diamondq.tengri.shim.http.lib.BoomException;

/**
 * A contract whose methods list an error that it declares and an error of an imported contract {@code Lib}, in the shape
 * that the schema generator gives (JH-D45 point 4): it is compiled with {@code -parameters}.
 */
@Contract("com.diamondq.tengri.test.ImportedErrorsApi")
public interface ImportedErrorsApi {

  String own() throws NotFoundException;

  String imported() throws BoomException;

  String qualified() throws BoomException;

  String unknown() throws BoomException;
}
