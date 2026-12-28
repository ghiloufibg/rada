package dev.rada.ir;

import dev.rada.core.RadaException;
import dev.rada.ir.Expr.ArrayGet;
import dev.rada.ir.Expr.ArrayLength;
import dev.rada.ir.Expr.Binary;
import dev.rada.ir.Expr.BinaryOp;
import dev.rada.ir.Expr.Call;
import dev.rada.ir.Expr.CallKind;
import dev.rada.ir.Expr.Cast;
import dev.rada.ir.Expr.Compare;
import dev.rada.ir.Expr.FieldGet;
import dev.rada.ir.Expr.InstanceOf;
import dev.rada.ir.Expr.Literal;
import dev.rada.ir.Expr.New;
import dev.rada.ir.Expr.NewArray;
import dev.rada.ir.Expr.Unary;
import dev.rada.ir.Expr.UnaryOp;
import dev.rada.ir.Expr.Uninit;
import dev.rada.ir.Expr.Var;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ConvertInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LocalVariable;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Builds the control-flow graph of a method and eliminates the operand stack inside each block. */
public final class MethodLifter {
  private final ClassDesc owner;
  private final MethodTypeDesc descriptor;
  private final boolean isStatic;
  private final List<Instruction> insns = new ArrayList<>();
  private final Map<Label, Integer> labelIndex = new HashMap<>();
  private final List<LocalVariable> localVariableTable = new ArrayList<>();
  private final List<java.lang.classfile.instruction.LocalVariableType> localVariableTypes =
      new ArrayList<>();
  private final List<ExceptionCatch> catches = new ArrayList<>();
  private LocalVariables locals;
  private final Map<String, Variable> stackVariables = new HashMap<>();
  private int uninitCounter;

  private int[] blockOf;
  private final Map<Integer, List<Expr>> entryStacks = new HashMap<>();
  private final Map<Integer, Variable> handlerVariables = new HashMap<>();

  private MethodLifter(final ClassDesc owner, final MethodModel method, final CodeModel code) {
    this.owner = owner;
    this.descriptor = method.methodTypeSymbol();
    this.isStatic = method.flags().has(java.lang.reflect.AccessFlag.STATIC);
    for (final CodeElement element : code.elementList()) {
      if (element instanceof Instruction i) {
        insns.add(i);
      } else if (element instanceof LabelTarget t) {
        labelIndex.put(t.label(), insns.size());
      } else if (element instanceof java.lang.classfile.instruction.LocalVariableType t) {
        localVariableTypes.add(t);
      } else if (element instanceof LocalVariable v) {
        localVariableTable.add(v);
      } else if (element instanceof ExceptionCatch c) {
        catches.add(c);
      }
    }
  }

  public static MethodBody lift(final ClassDesc owner, final MethodModel method) {
    final CodeModel code = method.code().orElseThrow();
    return new MethodLifter(owner, method, code).run();
  }

  private MethodBody run() {
    final TreeSet<Integer> leaders = collectLeaders();
    final List<Integer> starts = new ArrayList<>(leaders);
    blockOf = new int[insns.size() + 1];
    for (int b = 0; b < starts.size(); b++) {
      final int end = b + 1 < starts.size() ? starts.get(b + 1) : insns.size();
      for (int i = starts.get(b); i < end; i++) {
        blockOf[i] = b;
      }
    }
    blockOf[insns.size()] = starts.size();

    final LocalWebs.Result webs =
        LocalWebs.compute(insns, labelIndex, blockOf, starts, catches, isStatic, descriptor);
    this.locals =
        new LocalVariables(
            owner, isStatic, descriptor, localVariableTable, localVariableTypes, labelIndex, webs);

    for (int i = 0; i < insns.size(); i++) {
      final Instruction insn = insns.get(i);
      if (insn instanceof LoadInstruction l) {
        locals.bind(l.slot(), i, false);
      } else if (insn instanceof StoreInstruction s) {
        locals.bind(s.slot(), i, true);
      } else if (insn instanceof IncrementInstruction inc) {
        locals.bind(inc.slot(), i, false);
      }
    }

    final List<Cfg.TryRange> ranges = new ArrayList<>();
    for (final ExceptionCatch c : catches) {
      final int handlerStart = labelIndex.get(c.handler());
      final ClassDesc type = c.catchType().map(t -> t.asSymbol()).orElse(null);
      handlerVariables.merge(
          handlerStart,
          new Variable("?", type == null ? ConstantDescs.CD_Throwable : type, false),
          (a, b) ->
              a.type().equals(b.type()) ? a : new Variable("?", ConstantDescs.CD_Throwable, false));
    }
    for (final Map.Entry<Integer, Variable> e : new ArrayList<>(handlerVariables.entrySet())) {
      final int handlerStart = e.getKey();
      Variable named = null;
      if (handlerStart < insns.size()
          && insns.get(handlerStart) instanceof StoreInstruction s
          && s.typeKind() == TypeKind.REFERENCE) {
        named = locals.store(s.slot(), handlerStart, e.getValue().type());
      }
      final Variable exceptionVariable =
          named != null ? named : locals.named("ex", e.getValue().type());
      handlerVariables.put(handlerStart, exceptionVariable);
      entryStacks.put(blockOf[handlerStart], List.of(new Var(exceptionVariable)));
    }

    final List<Cfg.Block> blocks = new ArrayList<>();
    for (int b = 0; b < starts.size(); b++) {
      final int from = starts.get(b);
      final int to = b + 1 < starts.size() ? starts.get(b + 1) : insns.size();
      blocks.add(liftBlock(b, from, to));
    }
    for (final ExceptionCatch c : catches) {
      final int handlerStart = labelIndex.get(c.handler());
      ranges.add(
          new Cfg.TryRange(
              labelIndex.get(c.tryStart()),
              labelIndex.get(c.tryEnd()),
              blockOf[handlerStart],
              c.catchType().map(t -> t.asSymbol()).orElse(null),
              handlerVariables.get(handlerStart)));
    }
    return new MethodBody(
        descriptor,
        isStatic,
        locals.thisVariable(),
        locals.parameters(),
        new Cfg(blocks, 0, ranges),
        locals.genericTypes());
  }

  private TreeSet<Integer> collectLeaders() {
    final TreeSet<Integer> leaders = new TreeSet<>();
    leaders.add(0);
    for (int i = 0; i < insns.size(); i++) {
      final Instruction insn = insns.get(i);
      if (insn instanceof BranchInstruction br) {
        leaders.add(labelIndex.get(br.target()));
        addIfInRange(leaders, i + 1);
      } else if (insn instanceof TableSwitchInstruction ts) {
        leaders.add(labelIndex.get(ts.defaultTarget()));
        ts.cases().forEach(c -> leaders.add(labelIndex.get(c.target())));
        addIfInRange(leaders, i + 1);
      } else if (insn instanceof LookupSwitchInstruction ls) {
        leaders.add(labelIndex.get(ls.defaultTarget()));
        ls.cases().forEach(c -> leaders.add(labelIndex.get(c.target())));
        addIfInRange(leaders, i + 1);
      } else if (isReturn(insn.opcode()) || insn.opcode() == Opcode.ATHROW) {
        addIfInRange(leaders, i + 1);
      }
    }
    for (final ExceptionCatch c : catches) {
      addIfInRange(leaders, labelIndex.get(c.handler()));
      addIfInRange(leaders, labelIndex.get(c.tryStart()));
      addIfInRange(leaders, labelIndex.get(c.tryEnd()));
    }
    return leaders;
  }

  private void addIfInRange(final TreeSet<Integer> leaders, final int index) {
    if (index < insns.size()) {
      leaders.add(index);
    }
  }

  private static boolean isReturn(final Opcode op) {
    return op == Opcode.IRETURN
        || op == Opcode.LRETURN
        || op == Opcode.FRETURN
        || op == Opcode.DRETURN
        || op == Opcode.ARETURN
        || op == Opcode.RETURN;
  }

  private Cfg.Block liftBlock(final int id, final int from, final int to) {
    final BlockState state = new BlockState(entryStacks.getOrDefault(id, List.of()));
    int start = from;
    if (handlerVariables.containsKey(from) && insns.get(from) instanceof StoreInstruction) {
      start = from + 1;
      state.stack.clear();
    }
    Cfg.Terminator terminator = null;
    for (int i = start; i < to; i++) {
      final Cfg.Terminator t = state.step(insns.get(i), i);
      if (t != null) {
        terminator = t;
      }
    }
    if (terminator == null) {
      final int next = blockOf[to];
      state.flushStack(next);
      terminator = new Cfg.Terminator.Goto(next);
    }
    return new Cfg.Block(id, from, to, state.out, terminator);
  }

  /** One variable per (join block, stack depth), so each is consumed at exactly one place. */
  private Variable stackVariable(final int joinBlock, final int depth, final ClassDesc type) {
    return stackVariables.computeIfAbsent(
        joinBlock + ":" + depth,
        k ->
            new Variable(
                "stack" + Math.max(joinBlock, 0) + "_" + depth,
                type.equals(Types.NULL_TYPE) ? Types.OBJECT : type,
                false));
  }

  private static ClassDesc ofKind(final TypeKind kind) {
    return switch (kind) {
      case BYTE -> Types.BYTE;
      case SHORT -> Types.SHORT;
      case CHAR -> Types.CHAR;
      case INT -> Types.INT;
      case LONG -> Types.LONG;
      case FLOAT -> Types.FLOAT;
      case DOUBLE -> Types.DOUBLE;
      case BOOLEAN -> Types.BOOLEAN;
      case VOID -> Types.VOID;
      default -> Types.OBJECT;
    };
  }

  private final class BlockState {
    final List<Expr> stack = new ArrayList<>();
    final List<Stmt> out = new ArrayList<>();

    BlockState(final List<Expr> entry) {
      stack.addAll(entry);
    }

    Cfg.Terminator step(final Instruction insn, final int index) {
      if (insn instanceof LoadInstruction l) {
        stack.add(new Var(locals.load(l.slot(), index, ofKind(l.typeKind()))));
      } else if (insn instanceof StoreInstruction s) {
        final Expr value = pop();
        final Variable v = locals.store(s.slot(), index, value.type());
        emit(new Stmt.Assign(new Var(v), Exprs.coerce(value, v.type(), false)));
      } else if (insn instanceof IncrementInstruction inc) {
        final Variable v = locals.load(inc.slot(), index, Types.INT);
        final Expr sum =
            new Binary(BinaryOp.ADD, new Var(v), Exprs.intLiteral(inc.constant()), Types.INT);
        emit(
            new Stmt.Assign(
                new Var(v), v.type().equals(Types.INT) ? sum : new Cast(v.type(), sum)));
      } else if (insn instanceof ConstantInstruction c) {
        stack.add(constant(c));
      } else if (insn instanceof FieldInstruction f) {
        field(f);
      } else if (insn instanceof InvokeDynamicInstruction dynamic) {
        invokeDynamic(dynamic);
      } else if (insn instanceof InvokeInstruction inv) {
        invoke(inv);
      } else if (insn instanceof NewObjectInstruction n) {
        stack.add(new Uninit(++uninitCounter, n.className().asSymbol()));
      } else if (insn instanceof NewPrimitiveArrayInstruction n) {
        final ClassDesc component = ofKind(n.typeKind());
        stack.add(new NewArray(component.arrayType(), List.of(pop())));
      } else if (insn instanceof NewReferenceArrayInstruction n) {
        final ClassDesc component = n.componentType().asSymbol();
        stack.add(new NewArray(component.arrayType(), List.of(pop())));
      } else if (insn instanceof NewMultiArrayInstruction n) {
        final List<Expr> dims = new ArrayList<>();
        for (int i = 0; i < n.dimensions(); i++) {
          dims.add(0, pop());
        }
        stack.add(new NewArray(n.arrayType().asSymbol(), dims));
      } else if (insn instanceof TypeCheckInstruction t) {
        final Expr operand = pop();
        final ClassDesc type = t.type().asSymbol();
        stack.add(
            t.opcode() == Opcode.CHECKCAST
                ? new Cast(type, operand)
                : new InstanceOf(operand, type, null));
      } else if (insn instanceof ConvertInstruction c) {
        stack.add(new Cast(ofKind(c.toType()), pop()));
      } else if (insn instanceof BranchInstruction b) {
        return branch(b, index);
      } else if (insn instanceof TableSwitchInstruction ts) {
        final List<Integer> keys = new ArrayList<>();
        final List<Integer> targets = new ArrayList<>();
        ts.cases()
            .forEach(
                c -> {
                  keys.add(c.caseValue());
                  targets.add(blockOf[labelIndex.get(c.target())]);
                });
        return switchTerminator(pop(), keys, targets, blockOf[labelIndex.get(ts.defaultTarget())]);
      } else if (insn instanceof LookupSwitchInstruction ls) {
        final List<Integer> keys = new ArrayList<>();
        final List<Integer> targets = new ArrayList<>();
        ls.cases()
            .forEach(
                c -> {
                  keys.add(c.caseValue());
                  targets.add(blockOf[labelIndex.get(c.target())]);
                });
        return switchTerminator(pop(), keys, targets, blockOf[labelIndex.get(ls.defaultTarget())]);
      } else {
        return simple(insn);
      }
      return null;
    }

    private Cfg.Terminator switchTerminator(
        final Expr selector, final List<Integer> keys, final List<Integer> targets, final int def) {
      flushStack(-1);
      return new Cfg.Terminator.Switch(selector, keys, targets, def);
    }

    private Cfg.Terminator simple(final Instruction insn) {
      final Opcode op = insn.opcode();
      switch (op) {
        case NOP -> {}
        case RETURN -> {
          emit(new Stmt.Return(null));
          return new Cfg.Terminator.End();
        }
        case IRETURN, LRETURN, FRETURN, DRETURN, ARETURN -> {
          emit(new Stmt.Return(Exprs.coerce(pop(), descriptor.returnType(), false)));
          return new Cfg.Terminator.End();
        }
        case ATHROW -> {
          emit(new Stmt.Throw(pop()));
          return new Cfg.Terminator.End();
        }
        case POP -> discard(pop());
        case POP2 -> popTwoWords();
        case DUP -> duplicate(1, 0);
        case DUP_X1 -> duplicate(1, 1);
        case DUP_X2 -> duplicate(1, 2);
        case DUP2 -> duplicate(2, 0);
        case DUP2_X1 -> duplicate(2, 1);
        case DUP2_X2 -> duplicate(2, 2);
        case SWAP -> {
          final Expr a = pop();
          final Expr b = pop();
          stack.add(a);
          stack.add(b);
        }
        case ARRAYLENGTH -> stack.add(new ArrayLength(pop()));
        case IALOAD, LALOAD, FALOAD, DALOAD, AALOAD, BALOAD, CALOAD, SALOAD -> {
          final Expr index = pop();
          final Expr array = pop();
          stack.add(new ArrayGet(array, index, elementType(op, array)));
        }
        case IASTORE, LASTORE, FASTORE, DASTORE, AASTORE, BASTORE, CASTORE, SASTORE -> {
          final Expr value = pop();
          final Expr index = pop();
          final Expr array = pop();
          final ClassDesc element = elementType(op, array);
          emit(
              new Stmt.Assign(
                  new ArrayGet(array, index, element), Exprs.coerce(value, element, false)));
        }
        case LCMP, FCMPL, DCMPL -> compare(false);
        case FCMPG, DCMPG -> compare(true);
        case MONITORENTER -> emit(new Stmt.MonitorEnter(pop()));
        case MONITOREXIT -> emit(new Stmt.MonitorExit(pop()));
        default -> arithmetic(op);
      }
      return null;
    }

    private void compare(final boolean nanGreater) {
      final Expr right = pop();
      final Expr left = pop();
      stack.add(new Compare(left, right, nanGreater));
    }

    private ClassDesc elementType(final Opcode op, final Expr array) {
      final ClassDesc fromArray = array.type().isArray() ? array.type().componentType() : null;
      return switch (op) {
        case IALOAD, IASTORE -> Types.INT;
        case LALOAD, LASTORE -> Types.LONG;
        case FALOAD, FASTORE -> Types.FLOAT;
        case DALOAD, DASTORE -> Types.DOUBLE;
        case CALOAD, CASTORE -> Types.CHAR;
        case SALOAD, SASTORE -> Types.SHORT;
        case BALOAD, BASTORE ->
            fromArray != null && fromArray.equals(Types.BOOLEAN) ? Types.BOOLEAN : Types.BYTE;
        default -> fromArray != null ? fromArray : Types.OBJECT;
      };
    }

    private void arithmetic(final Opcode op) {
      final String name = op.name();
      final char prefix = name.charAt(0);
      final String operation = name.substring(1);
      final ClassDesc type =
          switch (prefix) {
            case 'I' -> Types.INT;
            case 'L' -> Types.LONG;
            case 'F' -> Types.FLOAT;
            case 'D' -> Types.DOUBLE;
            default -> throw new RadaException("Unsupported instruction " + op);
          };
      if (operation.equals("NEG")) {
        stack.add(new Unary(UnaryOp.NEG, pop(), type));
        return;
      }
      Expr right = pop();
      Expr left = pop();
      final BinaryOp binaryOp =
          switch (operation) {
            case "ADD" -> BinaryOp.ADD;
            case "SUB" -> BinaryOp.SUB;
            case "MUL" -> BinaryOp.MUL;
            case "DIV" -> BinaryOp.DIV;
            case "REM" -> BinaryOp.REM;
            case "SHL" -> BinaryOp.SHL;
            case "SHR" -> BinaryOp.SHR;
            case "USHR" -> BinaryOp.USHR;
            case "AND" -> BinaryOp.AND;
            case "OR" -> BinaryOp.OR;
            case "XOR" -> BinaryOp.XOR;
            default -> throw new RadaException("Unsupported instruction " + op);
          };
      ClassDesc resultType = type;
      final boolean logical =
          binaryOp == BinaryOp.AND || binaryOp == BinaryOp.OR || binaryOp == BinaryOp.XOR;
      if (logical && type.equals(Types.INT)) {
        if (left.type().equals(Types.BOOLEAN) || right.type().equals(Types.BOOLEAN)) {
          left = Exprs.coerce(left, Types.BOOLEAN, false);
          right = Exprs.coerce(right, Types.BOOLEAN, false);
          resultType = Types.BOOLEAN;
        }
      }
      stack.add(new Binary(binaryOp, left, right, resultType));
    }

    private Expr constant(final ConstantInstruction c) {
      final Object value = c.constantValue();
      if (value == ConstantDescs.NULL) {
        return new Literal(null, Types.NULL_TYPE);
      }
      return switch (value) {
        case Integer i -> new Literal(i, Types.INT);
        case Long l -> new Literal(l, Types.LONG);
        case Float f -> new Literal(f, Types.FLOAT);
        case Double d -> new Literal(d, Types.DOUBLE);
        case String s -> new Literal(s, Types.STRING);
        case ClassDesc d -> new Literal(d, ConstantDescs.CD_Class);
        default -> throw new RadaException("Unsupported constant " + value);
      };
    }

    private void field(final FieldInstruction f) {
      final ClassDesc fieldOwner = f.owner().asSymbol();
      final String name = f.name().stringValue();
      final ClassDesc type = f.typeSymbol();
      switch (f.opcode()) {
        case GETSTATIC -> stack.add(new FieldGet(null, fieldOwner, name, type));
        case GETFIELD -> stack.add(new FieldGet(pop(), fieldOwner, name, type));
        case PUTSTATIC ->
            emit(
                new Stmt.Assign(
                    new FieldGet(null, fieldOwner, name, type), Exprs.coerce(pop(), type, false)));
        case PUTFIELD -> {
          final Expr value = pop();
          final Expr target = pop();
          emit(
              new Stmt.Assign(
                  new FieldGet(target, fieldOwner, name, type), Exprs.coerce(value, type, false)));
        }
        default -> throw new RadaException("Unsupported field instruction " + f.opcode());
      }
    }

    private void invokeDynamic(final InvokeDynamicInstruction instruction) {
      final var entry = instruction.invokedynamic();
      final MethodTypeDesc type = entry.typeSymbol();
      final var bootstrap = entry.bootstrap();
      final var bootstrapHandle = bootstrap.bootstrapMethod().asSymbol();
      final String factory = bootstrapHandle.owner().descriptorString();
      final String method = bootstrapHandle.methodName();
      final List<Expr> args = new ArrayList<>();
      for (int i = type.parameterCount() - 1; i >= 0; i--) {
        args.add(0, Exprs.coerce(pop(), type.parameterType(i), true));
      }
      if (factory.equals("Ljava/lang/invoke/StringConcatFactory;")) {
        stack.add(concatenation(method, bootstrap.arguments(), args));
      } else if (factory.equals("Ljava/lang/invoke/LambdaMetafactory;")) {
        stack.add(lambda(entry.name().stringValue(), type, bootstrap.arguments(), args));
      } else if (factory.equals("Ljava/lang/runtime/ObjectMethods;")) {
        stack.add(new Expr.RecordMethod(entry.name().stringValue(), type.returnType()));
      } else if (factory.equals("Ljava/lang/runtime/SwitchBootstraps;")
          && method.equals("typeSwitch")) {
        final List<Object> labels = new ArrayList<>();
        for (final var label : bootstrap.arguments()) {
          labels.add(label.constantValue());
        }
        stack.add(new Expr.TypeSwitchIndex(args.get(0), args.get(1), labels));

      } else {
        throw new RadaException("Unsupported invokedynamic bootstrap " + factory + "." + method);
      }
    }

    /** Both factories join their arguments as strings; recipe markers say where each goes. */
    private Expr concatenation(
        final String method,
        final List<? extends java.lang.classfile.constantpool.LoadableConstantEntry> bootstrapArgs,
        final List<Expr> args) {
      final List<Expr> operands = new ArrayList<>();
      if (method.equals("makeConcat")) {
        operands.addAll(args);
      } else {
        final String recipe = (String) bootstrapArgs.get(0).constantValue();
        final StringBuilder literal = new StringBuilder();
        int nextArgument = 0;
        int nextConstant = 1;
        for (int i = 0; i < recipe.length(); i++) {
          final char c = recipe.charAt(i);
          if (c == '\u0001' || c == '\u0002') {
            if (literal.length() > 0) {
              operands.add(new Literal(literal.toString(), Types.STRING));
              literal.setLength(0);
            }
            if (c == '\u0001') {
              operands.add(args.get(nextArgument++));
            } else {
              operands.add(constantOperand(bootstrapArgs.get(nextConstant++).constantValue()));
            }
          } else {
            literal.append(c);
          }
        }
        if (literal.length() > 0) {
          operands.add(new Literal(literal.toString(), Types.STRING));
        }
      }
      return Exprs.concatenate(operands);
    }

    private Expr constantOperand(final Object value) {
      return switch (value) {
        case String s -> new Literal(s, Types.STRING);
        case Integer i -> new Literal(i, Types.INT);
        case Long l -> new Literal(l, Types.LONG);
        case Float f -> new Literal(f, Types.FLOAT);
        case Double d -> new Literal(d, Types.DOUBLE);
        default -> throw new RadaException("Unsupported concatenation constant " + value);
      };
    }

    private Expr lambda(
        final String samName,
        final MethodTypeDesc type,
        final List<? extends java.lang.classfile.constantpool.LoadableConstantEntry> bootstrapArgs,
        final List<Expr> captured) {
      final MethodTypeDesc samDescriptor = (MethodTypeDesc) bootstrapArgs.get(0).constantValue();
      final var implementation =
          (java.lang.constant.DirectMethodHandleDesc) bootstrapArgs.get(1).constantValue();
      final Handle.Kind kind =
          switch (implementation.kind()) {
            case STATIC, INTERFACE_STATIC -> Handle.Kind.STATIC;
            case VIRTUAL, INTERFACE_VIRTUAL -> Handle.Kind.VIRTUAL;
            case SPECIAL, INTERFACE_SPECIAL -> Handle.Kind.SPECIAL;
            case CONSTRUCTOR -> Handle.Kind.CONSTRUCTOR;
            default -> throw new RadaException("Unsupported method handle " + implementation);
          };
      final Handle handle =
          new Handle(
              kind,
              implementation.owner(),
              implementation.methodName(),
              MethodTypeDesc.ofDescriptor(implementation.lookupDescriptor()),
              implementation.isOwnerInterface());
      return new Expr.Lambda(type.returnType(), samName, samDescriptor, handle, captured);
    }

    private void invoke(final InvokeInstruction inv) {
      final MethodTypeDesc type = inv.typeSymbol();
      final List<Expr> args = new ArrayList<>();
      for (int i = type.parameterCount() - 1; i >= 0; i--) {
        args.add(0, Exprs.coerce(pop(), type.parameterType(i), true));
      }
      final ClassDesc target = inv.owner().asSymbol();
      final String name = inv.name().stringValue();
      final Expr call;
      switch (inv.opcode()) {
        case INVOKESTATIC -> call = new Call(CallKind.STATIC, null, target, name, type, args);
        case INVOKEVIRTUAL, INVOKEINTERFACE ->
            call = new Call(CallKind.VIRTUAL, pop(), target, name, type, args);
        case INVOKESPECIAL -> {
          final Expr receiver = pop();
          if (name.equals("<init>")) {
            construct(receiver, target, type, args);
            return;
          }
          final CallKind kind =
              target.equals(owner)
                  ? CallKind.SPECIAL_PRIVATE
                  : inv.isInterface() ? CallKind.INTERFACE_SUPER : CallKind.SUPER;
          call = new Call(kind, receiver, target, name, type, args);
        }
        default -> throw new RadaException("Unsupported invocation " + inv.opcode());
      }
      if (type.returnType().equals(Types.VOID)) {
        emit(new Stmt.ExprStmt(call));
      } else {
        stack.add(call);
      }
    }

    private void construct(
        final Expr receiver,
        final ClassDesc target,
        final MethodTypeDesc type,
        final List<Expr> args) {
      if (receiver instanceof Uninit u) {
        final New created = new New(u.type(), type, args);
        for (int i = 0; i < stack.size(); i++) {
          if (stack.get(i).equals(u)) {
            stack.set(i, created);
          }
        }
        return;
      }
      final CallKind kind =
          target.equals(owner) ? CallKind.THIS_CONSTRUCTOR : CallKind.SUPER_CONSTRUCTOR;
      emit(new Stmt.ExprStmt(new Call(kind, null, target, "<init>", type, args)));
    }

    private Cfg.Terminator branch(final BranchInstruction b, final int index) {
      final Opcode op = b.opcode();
      final int target = blockOf[labelIndex.get(b.target())];
      if (op == Opcode.GOTO || op == Opcode.GOTO_W) {
        flushStack(target);
        return new Cfg.Terminator.Goto(target);
      }
      final Expr condition = condition(op);
      final int fallThrough = blockOf[index + 1];
      flushStack(target, fallThrough);
      return new Cfg.Terminator.Branch(condition, target, fallThrough);
    }

    private Expr condition(final Opcode op) {
      switch (op) {
        case IFEQ -> {
          return zeroCompare(BinaryOp.EQ, pop());
        }
        case IFNE -> {
          return zeroCompare(BinaryOp.NE, pop());
        }
        case IFLT -> {
          return zeroCompare(BinaryOp.LT, pop());
        }
        case IFGE -> {
          return zeroCompare(BinaryOp.GE, pop());
        }
        case IFGT -> {
          return zeroCompare(BinaryOp.GT, pop());
        }
        case IFLE -> {
          return zeroCompare(BinaryOp.LE, pop());
        }
        case IFNULL -> {
          return new Binary(BinaryOp.EQ, pop(), new Literal(null, Types.NULL_TYPE), Types.BOOLEAN);
        }
        case IFNONNULL -> {
          return new Binary(BinaryOp.NE, pop(), new Literal(null, Types.NULL_TYPE), Types.BOOLEAN);
        }
        default -> {
          final Expr right = pop();
          final Expr left = pop();
          return switch (op) {
            case IF_ICMPEQ, IF_ACMPEQ -> relation(BinaryOp.EQ, left, right);
            case IF_ICMPNE, IF_ACMPNE -> relation(BinaryOp.NE, left, right);
            case IF_ICMPLT -> relation(BinaryOp.LT, left, right);
            case IF_ICMPGE -> relation(BinaryOp.GE, left, right);
            case IF_ICMPGT -> relation(BinaryOp.GT, left, right);
            case IF_ICMPLE -> relation(BinaryOp.LE, left, right);
            default -> throw new RadaException("Unsupported branch " + op);
          };
        }
      }
    }

    private Expr relation(final BinaryOp op, Expr left, Expr right) {
      if (left.type().equals(Types.BOOLEAN) || right.type().equals(Types.BOOLEAN)) {
        left = Exprs.coerce(left, Types.BOOLEAN, false);
        right = Exprs.coerce(right, Types.BOOLEAN, false);
      } else if (left.type().equals(Types.CHAR)) {
        right = Exprs.coerce(right, Types.CHAR, false);
      } else if (right.type().equals(Types.CHAR)) {
        left = Exprs.coerce(left, Types.CHAR, false);
      }
      return new Binary(op, left, right, Types.BOOLEAN);
    }

    private Expr zeroCompare(final BinaryOp op, final Expr value) {
      if (value instanceof Compare c) {
        return compareCondition(op, c);
      }
      if (value.type().equals(Types.BOOLEAN) && (op == BinaryOp.EQ || op == BinaryOp.NE)) {
        return op == BinaryOp.NE ? value : Exprs.negate(value);
      }
      return new Binary(op, value, Exprs.intLiteral(0), Types.BOOLEAN);
    }

    private Expr compareCondition(final BinaryOp op, final Compare c) {
      final boolean floating = Exprs.isFloating(c.left().type());
      if (!floating || op == BinaryOp.EQ || op == BinaryOp.NE) {
        return new Binary(op, c.left(), c.right(), Types.BOOLEAN);
      }
      final boolean exactForThisVariant =
          c.nanGreater()
              ? (op == BinaryOp.LT || op == BinaryOp.LE)
              : (op == BinaryOp.GT || op == BinaryOp.GE);
      if (exactForThisVariant) {
        return new Binary(op, c.left(), c.right(), Types.BOOLEAN);
      }
      return Exprs.negate(new Binary(op.negated(), c.left(), c.right(), Types.BOOLEAN));
    }

    Expr pop() {
      if (stack.isEmpty()) {
        throw new RadaException("Operand stack underflow");
      }
      return stack.remove(stack.size() - 1);
    }

    private void popTwoWords() {
      final Expr first = pop();
      if (!Types.isWide(first.type())) {
        discard(pop());
      }
      discard(first);
    }

    private void discard(final Expr e) {
      switch (e) {
        case Call c -> emit(new Stmt.ExprStmt(c));
        case New n -> emit(new Stmt.ExprStmt(n));
        case Cast c -> discard(c.operand());
        case Binary b -> {
          discard(b.left());
          discard(b.right());
        }
        case Unary u -> discard(u.operand());
        case FieldGet f -> {
          if (f.target() != null) {
            discard(f.target());
          }
        }
        case ArrayGet a -> {
          discard(a.array());
          discard(a.index());
        }
        case ArrayLength a -> discard(a.array());
        default -> {}
      }
    }

    private void duplicate(final int wordsToCopy, final int wordsToSkip) {
      int words = 0;
      int copyStart = stack.size();
      while (words < wordsToCopy) {
        copyStart--;
        words += Types.isWide(stack.get(copyStart).type()) ? 2 : 1;
      }
      int skipStart = copyStart;
      int skipped = 0;
      while (skipped < wordsToSkip) {
        skipStart--;
        skipped += Types.isWide(stack.get(skipStart).type()) ? 2 : 1;
      }
      spillThrough(stack.size() - 1);
      final List<Expr> copy = new ArrayList<>(stack.subList(copyStart, stack.size()));
      stack.addAll(skipStart, copy);
    }

    /** Makes every non-trivial entry up to and including index a variable, in evaluation order. */
    private void spillThrough(final int index) {
      for (int i = 0; i <= index; i++) {
        final Expr e = stack.get(i);
        if (!Exprs.isTrivial(e)) {
          stack.set(i, spill(e));
        }
      }
    }

    private Expr spill(final Expr e) {
      final Variable tmp = locals.temp(e.type().equals(Types.NULL_TYPE) ? Types.OBJECT : e.type());
      out.add(new Stmt.Assign(new Var(tmp), e));
      return new Var(tmp);
    }

    private void emit(final Stmt s) {
      final Variable written = writtenVariable(s);
      for (int i = 0; i < stack.size(); i++) {
        final Expr e = stack.get(i);
        if (!Exprs.isTrivial(e) || (written != null && Exprs.mentions(e, written))) {
          stack.set(i, spill(e));
        }
      }
      out.add(s);
    }

    private Variable writtenVariable(final Stmt s) {
      return s instanceof Stmt.Assign a && a.target() instanceof Var v ? v.variable() : null;
    }

    /** Stores remaining stack entries into stack variables so successors can read them. */
    void flushStack(final int... successors) {
      if (stack.isEmpty()) {
        return;
      }
      int joinBlock = -1;
      for (final int s : successors) {
        if (s >= 0) {
          joinBlock = s;
          break;
        }
      }
      final List<Expr> carried = new ArrayList<>();
      for (int depth = 0; depth < stack.size(); depth++) {
        final Expr e = stack.get(depth);
        if (e instanceof Uninit) {
          // an object between new and its constructor call has no value to store; carry it as is
          carried.add(e);
          continue;
        }
        final Variable v = stackVariable(joinBlock, depth, e.type());
        if (!(e instanceof Var existing && existing.variable().equals(v))) {
          out.add(new Stmt.Assign(new Var(v), Exprs.coerce(e, v.type(), false)));
        }
        carried.add(new Var(v));
      }
      stack.clear();
      for (final int s : successors) {
        if (s >= 0) {
          entryStacks.putIfAbsent(s, carried);
        }
      }
    }
  }
}
