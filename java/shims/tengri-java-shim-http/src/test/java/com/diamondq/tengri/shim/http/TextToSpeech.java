package com.diamondq.tengri.shim.http;

import com.diamondq.tengri.Contract;

/**
 * The text-to-speech contract of the example binding of EH-D3 (the file {@code kokoro-tts.yaml} of the test
 * resources), in the shape that the schema generator gives.
 */
@Contract("com.diamondq.tengri.test.TextToSpeech")
public interface TextToSpeech {

  byte[] synthesize(String text, String voice) throws InvalidTextException;
}
