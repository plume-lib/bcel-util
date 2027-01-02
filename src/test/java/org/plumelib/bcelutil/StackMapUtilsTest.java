package org.plumelib.bcelutil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.plumelib.bcelutil.Fixtures.methodGen;

import java.io.IOException;
import java.util.Arrays;
import org.apache.bcel.Const;
import org.apache.bcel.Repository;
import org.apache.bcel.classfile.Attribute;
import org.apache.bcel.classfile.ConstantPool;
import org.apache.bcel.classfile.LocalVariable;
import org.apache.bcel.classfile.Method;
import org.apache.bcel.classfile.StackMap;
import org.apache.bcel.classfile.StackMapEntry;
import org.apache.bcel.classfile.StackMapType;
import org.apache.bcel.generic.ASTORE;
import org.apache.bcel.generic.ArrayType;
import org.apache.bcel.generic.ClassGen;
import org.apache.bcel.generic.ConstantPoolGen;
import org.apache.bcel.generic.IINC;
import org.apache.bcel.generic.ILOAD;
import org.apache.bcel.generic.ISTORE;
import org.apache.bcel.generic.InstructionConst;
import org.apache.bcel.generic.InstructionFactory;
import org.apache.bcel.generic.InstructionHandle;
import org.apache.bcel.generic.InstructionList;
import org.apache.bcel.generic.LoadInstruction;
import org.apache.bcel.generic.MethodGen;
import org.apache.bcel.generic.NEW;
import org.apache.bcel.generic.ObjectType;
import org.apache.bcel.generic.Type;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Tests for the type-conversion and attribute helpers in {@link StackMapUtils}. StackMapUtils is
 * abstract and its members are protected, so the tests reach them through {@link Subject}.
 */
final class StackMapUtilsTest {

  /** Creates a StackMapUtilsTest. */
  StackMapUtilsTest() {}

  /** Gives the tests an instance of the abstract class under test. */
  private static final class Subject extends StackMapUtils {
    /** Creates a Subject. */
    Subject() {}
  }

  /** The object under test. */
  private final Subject subject = new Subject();

  /**
   * Points {@link #subject} at the constant pool of the fixture class's method with the given name,
   * and returns that method.
   *
   * @param name the name of the method to return
   * @return a MethodGen for the fixture class's method named {@code name}
   */
  private MethodGen useMethod(String name) {
    MethodGen mg = methodGen(name);
    subject.pool = mg.getConstantPool();
    return mg;
  }

  // addString

  @Test
  void addStringAppendsToTheEnd() {
    assertArrayEquals(new String[] {"a"}, subject.addString(new String[0], "a"));
    assertArrayEquals(
        new String[] {"a", "b", "c"}, subject.addString(new String[] {"a", "b"}, "c"));
  }

  @Test
  void addStringDoesNotModifyItsArgument() {
    String[] original = {"a", "b"};
    subject.addString(original, "c");
    assertArrayEquals(new String[] {"a", "b"}, original);
  }

  // typeToClassGetName

  @Test
  void typeToClassGetNameConvertsPrimitives() {
    assertEquals("int", StackMapUtils.typeToClassGetName(Type.INT));
    assertEquals("boolean", StackMapUtils.typeToClassGetName(Type.BOOLEAN));
    assertEquals("double", StackMapUtils.typeToClassGetName(Type.DOUBLE));
    assertEquals("void", StackMapUtils.typeToClassGetName(Type.VOID));
  }

  @Test
  void typeToClassGetNameConvertsObjectTypes() {
    assertEquals("java.lang.String", StackMapUtils.typeToClassGetName(Type.STRING));
    assertEquals(
        "java.util.Map$Entry",
        StackMapUtils.typeToClassGetName(new ObjectType("java.util.Map$Entry")));
  }

  @Test
  void typeToClassGetNameConvertsArrayTypesToDottedDescriptors() {
    assertEquals("[I", StackMapUtils.typeToClassGetName(new ArrayType(Type.INT, 1)));
    assertEquals("[[I", StackMapUtils.typeToClassGetName(new ArrayType(Type.INT, 2)));
    // The signature's slashes become dots.
    assertEquals(
        "[Ljava.lang.String;", StackMapUtils.typeToClassGetName(new ArrayType(Type.STRING, 1)));
  }

  // Type <-> StackMapType

  @Test
  void integralTypesBecomeItemInteger() {
    for (Type t : new Type[] {Type.BOOLEAN, Type.CHAR, Type.BYTE, Type.SHORT, Type.INT}) {
      StackMapType smt = subject.generateStackMapTypeFromType(t);
      assertEquals(Const.ITEM_Integer, smt.getType(), "for " + t);
      // All of these are int in the JVM's verification type system.
      assertEquals(Type.INT, subject.generateTypeFromStackMapType(smt), "for " + t);
    }
  }

  @Test
  void floatingPointAndLongTypesRoundTrip() {
    for (Type t : new Type[] {Type.FLOAT, Type.DOUBLE, Type.LONG}) {
      StackMapType smt = subject.generateStackMapTypeFromType(t);
      assertEquals(t, subject.generateTypeFromStackMapType(smt), "for " + t);
    }
  }

  @Test
  void objectTypesRoundTrip() {
    StackMapType smt = subject.generateStackMapTypeFromType(Type.STRING);
    assertEquals(Const.ITEM_Object, smt.getType());
    assertEquals(Type.STRING, subject.generateTypeFromStackMapType(smt));
  }

  @Test
  void arrayTypesRoundTrip() {
    ArrayType intArray = new ArrayType(Type.INT, 2);
    StackMapType smt = subject.generateStackMapTypeFromType(intArray);
    assertEquals(Const.ITEM_Object, smt.getType());
    assertEquals(intArray, subject.generateTypeFromStackMapType(smt));

    ArrayType stringArray = new ArrayType(Type.STRING, 1);
    assertEquals(
        stringArray,
        subject.generateTypeFromStackMapType(subject.generateStackMapTypeFromType(stringArray)));
  }

  @Test
  void voidHasNoStackMapType() {
    assertThrows(RuntimeException.class, () -> subject.generateStackMapTypeFromType(Type.VOID));
  }

  @Test
  void itemBogusBecomesNull() {
    // "ITEM_Bogus" is 'top' (undefined) in the JVM's verification nomenclature.
    StackMapType bogus = new StackMapType(Const.ITEM_Bogus, -1, subject.pool.getConstantPool());
    assertNull(subject.generateTypeFromStackMapType(bogus));
  }

  // fixLocalVariableTable

  /**
   * A class for which javac stores uninitialized objects in local variables. It does so if an
   * argument to a constructor is a {@code switch} expression that contains a {@code try} statement.
   */
  public static class UninitializedLocals {
    /** The value of this object. */
    public final int value;

    /**
     * Creates an UninitializedLocals.
     *
     * @param value an integer to store in the new object
     */
    public UninitializedLocals(int value) {
      this.value = value;
    }

    /**
     * Creates an UninitializedLocals. The compiled code stores {@code this} in a local variable
     * before calling {@code this(int)}.
     *
     * @param s a string that might represent an integer
     * @param useFallback true if the constructor uses the value 1 rather than parsing {@code s}
     */
    public UninitializedLocals(String s, boolean useFallback) {
      this(
          switch (useFallback ? 1 : 0) {
            case 0 -> {
              try {
                yield Integer.parseInt(s);
              } catch (NumberFormatException e) {
                yield -1;
              }
            }
            default -> 1;
          });
    }

    /**
     * Returns a new StringBuilder. The compiled code stores the uninitialized StringBuilder in a
     * local variable.
     *
     * @param s a string that might represent an integer
     * @param useFallback true if this method uses the capacity 1 rather than parsing {@code s}
     * @return a new StringBuilder
     */
    public static StringBuilder create(String s, boolean useFallback) {
      return new StringBuilder(
          switch (useFallback ? 1 : 0) {
            case 0 -> {
              try {
                yield Integer.parseInt(s);
              } catch (NumberFormatException e) {
                yield 2;
              }
            }
            default -> 1;
          });
    }

    /**
     * Returns a new StringBuilder, or null if its capacity would be negative. The compiled code
     * stores the uninitialized StringBuilder in a local variable. The handler of the outer {@code
     * try} statement is reachable both from code before that store and from code after it.
     *
     * @param s a string that might represent an integer
     * @param useFallback true if this method uses the capacity 1 rather than parsing {@code s}
     * @return a new StringBuilder, or null
     */
    public static @Nullable StringBuilder createWithinTry(String s, boolean useFallback) {
      try {
        return new StringBuilder(
            switch (useFallback ? 1 : 0) {
              case 0 -> {
                try {
                  yield Integer.parseInt(s);
                } catch (NumberFormatException e) {
                  yield 2;
                }
              }
              default -> 1;
            });
      } catch (NegativeArraySizeException e) {
        return null;
      }
    }
  }

  /** Defines classes from bytes. */
  private static final class BytesClassLoader extends ClassLoader {
    /** Creates a BytesClassLoader. */
    BytesClassLoader() {}

    /**
     * Defines a class.
     *
     * @param bytes the contents of a class file
     * @return the class that {@code bytes} represents
     */
    Class<?> define(byte[] bytes) {
      return defineClass(null, bytes, 0, bytes.length);
    }
  }

  /**
   * Calls {@code fixLocalVariableTable} on {@code method}. Asserts that, for each of {@code slots},
   * the call created a local variable table entry whose type is {@code type} and whose live range
   * includes every instruction that loads the slot.
   *
   * @param cg a class; this method replaces {@code method} in it
   * @param method a method of {@code cg} that lacks a local variable table entry for each of {@code
   *     slots}
   * @param type the expected type of each new entry
   * @param slots the local variable slots that hold an uninitialized object
   * @return the modified class, loaded into the JVM
   * @throws IOException if BCEL cannot create the stack map table
   */
  private Class<?> checkNewLocals(ClassGen cg, Method method, Type type, int... slots)
      throws IOException {
    MethodGen mg = new MethodGen(method, cg.getClassName(), cg.getConstantPool());
    subject.pool = cg.getConstantPool();
    subject.setCurrentStackMapTable(mg, cg.getMajor());
    subject.fixLocalVariableTable(mg);
    subject.createNewStackMapAttribute(mg);
    mg.setMaxStack();
    Method newMethod = mg.getMethod();
    LocalVariable[] locals =
        Fixtures.nonNull(newMethod.getLocalVariableTable(), "local variable table")
            .getLocalVariableTable();
    for (int slot : slots) {
      LocalVariable[] newLocals =
          Arrays.stream(locals)
              .filter(lv -> lv.getIndex() == slot && lv.getName().startsWith("DaIkOnTeMp"))
              .toArray(LocalVariable[]::new);
      assertEquals(1, newLocals.length, () -> "slot " + slot + " in " + Arrays.toString(locals));
      LocalVariable newLocal = newLocals[0];
      assertEquals(type.getSignature(), newLocal.getSignature());
      int start = newLocal.getStartPC();
      int end = start + newLocal.getLength();
      int numLoads = 0;
      for (InstructionHandle ih : mg.getInstructionList()) {
        if (ih.getInstruction() instanceof LoadInstruction load && load.getIndex() == slot) {
          numLoads++;
          int position = ih.getPosition();
          assertTrue(
              start <= position && position < end,
              () -> newLocal + " does not include the load at " + position);
        }
      }
      assertTrue(numLoads > 0, () -> "no instruction loads slot " + slot);
    }
    cg.replaceMethod(method, newMethod);
    return new BytesClassLoader().define(cg.getJavaClass().getBytes());
  }

  /**
   * Returns the method of {@code cg} that has the given name and whose first parameter is a String.
   *
   * @param cg a class
   * @param name the name of a method in {@code cg}, such as "create"
   * @return the method named {@code name} whose first parameter is a String
   */
  private static Method methodWithStringParameter(ClassGen cg, String name) {
    for (Method m : cg.getMethods()) {
      if (m.getName().equals(name) && m.getSignature().startsWith("(Ljava/lang/String;")) {
        return m;
      }
    }
    throw new AssertionError("no method named " + name);
  }

  /**
   * Returns the method of {@link UninitializedLocals} that has the given name and whose first
   * parameter is a String.
   *
   * @param name a method name, such as "create"
   * @return the method named {@code name} whose first parameter is a String
   * @throws ClassNotFoundException if BCEL cannot read the class
   */
  static MethodGen uninitializedLocalsMethod(String name) throws ClassNotFoundException {
    ClassGen cg = new ClassGen(Repository.lookupClass(UninitializedLocals.class));
    return new MethodGen(
        methodWithStringParameter(cg, name), cg.getClassName(), cg.getConstantPool());
  }

  /**
   * Calls a static method. Throws an AssertionError if the static method returns null.
   *
   * @param method a static method
   * @param args the arguments to {@code method}
   * @return the result of {@code method}, which is non-null
   * @throws ReflectiveOperationException if {@code method} is inaccessible or throws an exception
   */
  @SuppressWarnings("nullness:argument") // the receiver of a static method is null
  private static Object invokeStatic(java.lang.reflect.Method method, Object... args)
      throws ReflectiveOperationException {
    return Fixtures.nonNull(method.invoke(null, args), "result of " + method);
  }

  @Test
  void stackMapEntryHasLocalWithUninitializedObject() throws Exception {
    ClassGen cg = new ClassGen(Repository.lookupClass(UninitializedLocals.class));
    Class<?> c =
        checkNewLocals(
            cg,
            methodWithStringParameter(cg, "create"),
            new ObjectType("java.lang.StringBuilder"),
            2,
            3);
    var create = c.getMethod("create", String.class, boolean.class);
    assertEquals(5, ((StringBuilder) invokeStatic(create, "5", false)).capacity());
    assertEquals(2, ((StringBuilder) invokeStatic(create, "x", false)).capacity());
    assertEquals(1, ((StringBuilder) invokeStatic(create, "5", true)).capacity());
  }

  @Test
  void stackMapEntryHasLocalWithUninitializedObjectWithinTry() throws Exception {
    ClassGen cg = new ClassGen(Repository.lookupClass(UninitializedLocals.class));
    // Slot 2 also holds an uninitialized object, but `fixLocalVariableTable` creates no entry for
    // it, because the exception parameter of the outer `try` statement has an entry for slot 2.
    Class<?> c =
        checkNewLocals(
            cg,
            methodWithStringParameter(cg, "createWithinTry"),
            new ObjectType("java.lang.StringBuilder"),
            3);
    var create = c.getMethod("createWithinTry", String.class, boolean.class);
    assertEquals(5, ((StringBuilder) invokeStatic(create, "5", false)).capacity());
    assertEquals(2, ((StringBuilder) invokeStatic(create, "x", false)).capacity());
    assertEquals(1, ((StringBuilder) invokeStatic(create, "5", true)).capacity());
    @SuppressWarnings("nullness:argument") // the method is static, so it has no receiver
    Object negativeCapacity = create.invoke(null, "-1", false);
    assertNull(negativeCapacity);
  }

  @Test
  @SuppressWarnings("signedness:argument") // an UninitializedLocals is not a number
  void stackMapEntryHasLocalWithUninitializedThis() throws Exception {
    ClassGen cg = new ClassGen(Repository.lookupClass(UninitializedLocals.class));
    Class<?> c =
        checkNewLocals(
            cg,
            methodWithStringParameter(cg, "<init>"),
            Type.getType(UninitializedLocals.class),
            3);
    var constructor = c.getConstructor(String.class, boolean.class);
    var value = c.getField("value");
    assertEquals(5, value.getInt(constructor.newInstance("5", false)));
    assertEquals(-1, value.getInt(constructor.newInstance("x", false)));
    assertEquals(1, value.getInt(constructor.newInstance("5", true)));
  }

  @Test
  void localWithUninitializedObjectIsInNoStackMapEntry() throws Exception {
    ClassGen cg =
        new ClassGen(
            "Generated", "java.lang.Object", "Generated.java", Const.ACC_PUBLIC, new String[0]);
    cg.setMajor(Const.MAJOR_1_8);
    InstructionFactory ifact = new InstructionFactory(cg);
    InstructionList il = new InstructionList();
    il.append(ifact.createNew(Type.OBJECT));
    il.append(InstructionConst.DUP);
    il.append(new ASTORE(0));
    il.append(
        ifact.createInvoke(
            "java.lang.Object", "<init>", Type.VOID, Type.NO_ARGS, Const.INVOKESPECIAL));
    il.append(InstructionConst.ALOAD_0);
    il.append(InstructionConst.ARETURN);
    MethodGen mg =
        new MethodGen(
            Const.ACC_PUBLIC | Const.ACC_STATIC,
            Type.OBJECT,
            Type.NO_ARGS,
            new String[0],
            "create",
            "Generated",
            il,
            cg.getConstantPool());
    mg.setMaxStack();
    Method method = mg.getMethod();
    cg.addMethod(method);
    Class<?> c = checkNewLocals(cg, method, Type.OBJECT, 0);
    assertEquals(Object.class, invokeStatic(c.getMethod("create")).getClass());
  }

  @Test
  void slotChangesFromObjectToIntThenIsUndefined() throws Exception {
    checkSlotChangesFromObjectToInt(true);
  }

  @Test
  void slotChangesFromObjectToIntAndStaysLive() throws Exception {
    checkSlotChangesFromObjectToInt(false);
  }

  /**
   * Tests {@code fixLocalVariableTable} on a method in which slot 0 holds an uninitialized object,
   * then the same object after initialization, then an integer. The stack map entries for those
   * three types all have the same number of local variables.
   *
   * @param undefineAtEnd if true, the method has a final stack map entry with no local variables
   * @throws Exception if the method cannot be created, loaded, or run
   */
  private void checkSlotChangesFromObjectToInt(boolean undefineAtEnd) throws Exception {
    ClassGen cg =
        new ClassGen(
            "Generated", "java.lang.Object", "Generated.java", Const.ACC_PUBLIC, new String[0]);
    cg.setMajor(Const.MAJOR_1_8);
    ConstantPoolGen cpg = cg.getConstantPool();
    InstructionFactory ifact = new InstructionFactory(cg);
    InstructionList il = new InstructionList();
    il.append(InstructionConst.ICONST_0);
    il.append(new ISTORE(1));
    InstructionHandle newInst = il.append(ifact.createNew(Type.OBJECT));
    il.append(InstructionConst.DUP);
    il.append(new ASTORE(0));
    InstructionHandle uninitialized =
        il.append(
            ifact.createInvoke(
                "java.lang.Object", "<init>", Type.VOID, Type.NO_ARGS, Const.INVOKESPECIAL));
    InstructionHandle initialized = il.append(InstructionConst.ICONST_5);
    il.append(new ISTORE(0));
    InstructionHandle integer = il.append(new IINC(0, 1));
    il.append(new ILOAD(0));
    InstructionHandle end = il.append(InstructionConst.IRETURN);
    il.setPositions();

    int objectIndex = cpg.addClass("java.lang.Object");
    int attributeNameIndex = cpg.addUtf8("StackMapTable");
    ConstantPool cp = cpg.getConstantPool();
    StackMapType newType = new StackMapType(Const.ITEM_NewObject, newInst.getPosition(), cp);
    StackMapType objectType = new StackMapType(Const.ITEM_Object, objectIndex, cp);
    StackMapType intType = new StackMapType(Const.ITEM_Integer, -1, cp);
    StackMapType[] none = {};
    StackMapType[] newAndInt = {newType, intType};
    StackMapType[] objectAndInt = {objectType, intType};
    StackMapType[] intAndInt = {intType, intType};
    StackMapEntry[] frames = {
      fullFrame(-1, uninitialized, newAndInt, new StackMapType[] {newType}, cp),
      fullFrame(uninitialized.getPosition(), initialized, objectAndInt, none, cp),
      fullFrame(initialized.getPosition(), integer, intAndInt, none, cp),
      fullFrame(integer.getPosition(), end, none, new StackMapType[] {intType}, cp)
    };
    StackMap stackMap = new StackMap(attributeNameIndex, 0, new StackMapEntry[0], cp);
    // `setStackMap` also sets the attribute's length.
    stackMap.setStackMap(
        Arrays.stream(frames).limit(undefineAtEnd ? 4 : 3).toArray(StackMapEntry[]::new));

    MethodGen mg =
        new MethodGen(
            Const.ACC_PUBLIC | Const.ACC_STATIC,
            Type.INT,
            Type.NO_ARGS,
            new String[0],
            "six",
            "Generated",
            il,
            cpg);
    mg.addCodeAttribute(stackMap);
    mg.setMaxLocals();
    mg.setMaxStack();

    subject.pool = cpg;
    subject.setCurrentStackMapTable(mg, cg.getMajor());
    subject.fixLocalVariableTable(mg);
    subject.createNewStackMapAttribute(mg);
    Method method = mg.getMethod();

    LocalVariable[] locals =
        Fixtures.nonNull(method.getLocalVariableTable(), "local variable table")
            .getLocalVariableTable();
    String[] slot0 =
        Arrays.stream(locals)
            .filter(lv -> lv.getIndex() == 0)
            .map(lv ->
                lv.getSignature()
                    + " "
                    + lv.getStartPC()
                    + "-"
                    + (lv.getStartPC() + lv.getLength()))
            .toArray(String[]::new);
    assertArrayEquals(
        new String[] {
          "Ljava/lang/Object; " + uninitialized.getPosition() + "-" + integer.getPosition(),
          "I " + integer.getPosition() + "-" + end.getPosition()
        },
        slot0);

    cg.addMethod(method);
    Class<?> c = new BytesClassLoader().define(cg.getJavaClass().getBytes());
    assertEquals(6, invokeStatic(c.getMethod("six")));
  }

  /**
   * Returns a full-frame stack map entry.
   *
   * @param previousPosition the position of the previous stack map entry, or -1 if there is none
   * @param ih the instruction that the entry describes
   * @param locals the types of the local variables
   * @param stack the types of the operand stack items
   * @param cp the constant pool
   * @return a full-frame stack map entry
   */
  private static StackMapEntry fullFrame(
      int previousPosition,
      InstructionHandle ih,
      StackMapType[] locals,
      StackMapType[] stack,
      ConstantPool cp) {
    return new StackMapEntry(
        Const.FULL_FRAME, ih.getPosition() - previousPosition - 1, locals, stack, cp);
  }

  // getSize

  @Test
  void longAndDoubleOccupyTwoSlots() {
    assertEquals(2, subject.getSize(subject.generateStackMapTypeFromType(Type.LONG)));
    assertEquals(2, subject.getSize(subject.generateStackMapTypeFromType(Type.DOUBLE)));
  }

  @Test
  void otherTypesOccupyOneSlot() {
    assertEquals(1, subject.getSize(subject.generateStackMapTypeFromType(Type.INT)));
    assertEquals(1, subject.getSize(subject.generateStackMapTypeFromType(Type.FLOAT)));
    assertEquals(1, subject.getSize(subject.generateStackMapTypeFromType(Type.STRING)));
    assertEquals(
        1, subject.getSize(subject.generateStackMapTypeFromType(new ArrayType(Type.INT, 1))));
  }

  // Attribute helpers

  @Test
  void stackMapTableIsFoundOnAMethodWithBranches() {
    // "sum" contains a loop, so javac emits a StackMapTable for it.
    Attribute found =
        Fixtures.nonNull(
            subject.getStackMapTableAttribute(useMethod("sum")), "sum's StackMapTable attribute");
    assertEquals("StackMapTable", subject.getAttributeName(found));
  }

  @Test
  void stackMapTableIsAbsentFromAStraightLineMethod() {
    // "getValue" has no branches, so it needs no StackMapTable.
    assertNull(subject.getStackMapTableAttribute(useMethod("getValue")));
  }

  @Test
  void attributeNameDeterminesTheAttributePredicates() {
    MethodGen mg = useMethod("sum");
    int examined = 0;
    for (Attribute a : mg.getCodeAttributes()) {
      String name = subject.getAttributeName(a);
      assertFalse(name.isEmpty(), "an attribute name should not be empty");
      assertEquals(name.equals("LocalVariableTypeTable"), subject.isLocalVariableTypeTable(a));
      assertEquals(name.equals("StackMapTable"), subject.isStackMapTable(a));
      examined++;
    }
    assertEquals(mg.getCodeAttributes().length, examined);
  }

  @Test
  void removeLocalVariableTypeTableLeavesOtherAttributes() {
    MethodGen mg = useMethod("sum");
    subject.removeLocalVariableTypeTable(mg);
    for (Attribute a : mg.getCodeAttributes()) {
      assertFalse(subject.isLocalVariableTypeTable(a));
    }
  }

  // Uninitialized objects

  /**
   * Tests that {@code updateUninitializedNewOffsets} works even if the new offset of one NEW
   * instruction is the old offset of another one.
   */
  @Test
  void updateUninitializedNewOffsetsHandlesOverlappingOffsets() {
    ConstantPoolGen cpg = useMethod("sum").getConstantPool();
    int classIndex = cpg.addClass("java.lang.Object");
    // Many instructions, so that no iteration order of a hash table is likely to hide a problem.
    int numNews = 10;
    InstructionHandle[] news = new InstructionHandle[numNews];
    StackMapType[] stack = new StackMapType[2 * numNews];
    InstructionList il = new InstructionList();
    for (int i = 0; i < numNews; i++) {
      news[i] = il.append(new NEW(classIndex));
      il.append(InstructionConst.DUP);
    }
    il.append(InstructionConst.NOP);
    il.setPositions();
    int pairLength = news[1].getPosition();
    for (int i = 0; i < stack.length; i++) {
      stack[i] =
          new StackMapType(Const.ITEM_NewObject, news[i / 2].getPosition(), cpg.getConstantPool());
    }
    StackMapEntry frame =
        new StackMapEntry(
            Const.FULL_FRAME,
            il.getEnd().getPosition(),
            new StackMapType[0],
            stack,
            cpg.getConstantPool());
    subject.stackMapTable = new StackMapEntry[] {frame};
    subject.buildUninitializedNewMap(il);

    // Move each NEW instruction to the old offset of the next one.
    for (int i = 0; i < pairLength; i++) {
      il.insert(InstructionConst.NOP);
    }
    subject.updateUninitializedNewOffsets(il);

    StackMapType[] updated = frame.getTypesOfStackItems();
    for (int i = 0; i < updated.length; i++) {
      assertEquals(news[i / 2].getPosition(), updated[i].getIndex(), "for stack item " + i);
    }
  }
}
