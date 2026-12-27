package com.diamondq.tengri.schema.generator.names;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The reserved words of the major languages (ES-D3). ES-D3 does not list the languages, so this list is the
 * implementer's choice: the languages that the design names or implies as hosts or plugins (Java, Python, C, Rust)
 * plus the other widely used ones (C++, C#, Go, JavaScript, Kotlin, Swift). TypeScript adds no reserved word to those of
 * JavaScript. Adding a language here makes
 * a schema stricter. Words are compared exactly as written (case-sensitive), as in each language. Contextual words
 * that a language still allows as an identifier (for example Kotlin's {@code value} or Python's {@code match}) are
 * not listed.
 */
public final class ReservedWords {

  private static final Map<String, Set<String>> BY_LANGUAGE = Map.ofEntries(
    Map.entry("Java", words("abstract assert boolean break byte case catch char class const continue default do double "
      + "else enum extends final finally float for goto if implements import instanceof int interface long native new "
      + "package private protected public return short static strictfp super switch synchronized this throw throws "
      + "transient try void volatile while true false null _")),
    Map.entry("Python", words("False None True and as assert async await break class continue def del elif else except "
      + "finally for from global if import in is lambda nonlocal not or pass raise return try while with yield")),
    Map.entry("JavaScript", words("await break case catch class const continue debugger default delete do else enum "
      + "export extends false finally for function if import in instanceof new null return super switch this throw "
      + "true try typeof var void while with yield let static implements interface package private protected "
      + "public")),
    Map.entry("C", words("auto break case char const continue default do double else enum extern float for goto if "
      + "inline int long register restrict return short signed sizeof static struct switch typedef union unsigned "
      + "void volatile while _Bool _Complex _Imaginary")),
    Map.entry("C++", words("alignas alignof and and_eq asm bitand bitor bool catch char8_t char16_t char32_t class "
      + "compl concept consteval constexpr constinit const_cast co_await co_return co_yield decltype delete "
      + "dynamic_cast explicit export false friend mutable namespace new noexcept not not_eq nullptr operator or "
      + "or_eq private protected public reinterpret_cast requires static_assert static_cast template this "
      + "thread_local throw true try typeid typename using virtual wchar_t xor xor_eq")),
    Map.entry("C#", words("abstract as base bool break byte case catch char checked class const continue decimal "
      + "default delegate do double else enum event explicit extern false finally fixed float for foreach goto if "
      + "implicit in int interface internal is lock long namespace new null object operator out override params "
      + "private protected public readonly ref return sbyte sealed short sizeof stackalloc static string struct "
      + "switch this throw true try typeof uint ulong unchecked unsafe ushort using virtual void volatile while")),
    Map.entry("Go", words("break case chan const continue default defer else fallthrough for func go goto if import "
      + "interface map package range return select struct switch type var")),
    Map.entry("Rust", words("as async await break const continue crate dyn else enum extern false fn for if impl in "
      + "let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where "
      + "while abstract become box do final macro override priv try typeof unsized virtual yield")),
    Map.entry("Kotlin", words("as break class continue do else false for fun if in interface is null object package "
      + "return super this throw true try typealias typeof val var when while")),
    Map.entry("Swift", words("associatedtype class deinit enum extension fileprivate func import init inout internal "
      + "let open operator private precedencegroup protocol public rethrows static struct subscript typealias var "
      + "break case catch continue default defer do else fallthrough for guard if in repeat return throw switch "
      + "where while Any as await false is nil self Self super throws true try")));

  private ReservedWords() {
  }

  private static Set<String> words(String list) {
    return Set.of(list.split(" "));
  }

  /**
   * @return the languages whose reserved words are refused, in no fixed order
   */
  public static Set<String> languages() {
    return BY_LANGUAGE.keySet();
  }

  /**
   * @param language one of {@link #languages()}
   * @return the reserved words of that language
   */
  public static Set<String> of(String language) {
    Set<String> words = BY_LANGUAGE.get(language);
    if (words == null)
      throw new IllegalArgumentException("Unknown language " + language);
    return words;
  }

  /**
   * @param name a name
   * @return the languages (sorted) in which the name is reserved, empty if none
   */
  public static List<String> languagesReserving(String name) {
    return BY_LANGUAGE.entrySet().stream().filter(e -> e.getValue().contains(name)).map(Map.Entry::getKey).sorted()
      .toList();
  }

  /**
   * @param name a name
   * @return the first language (alphabetically) in which the name is reserved
   */
  public static Optional<String> firstLanguageReserving(String name) {
    return languagesReserving(name).stream().findFirst();
  }
}
