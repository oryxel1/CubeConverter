/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
grammar Bedrock;

options { caseInsensitive = true; }

program
    : body=statements? end=EOF
    ;

statements
    : items+=statement (SEMI (items+=statement)?)*
    ;

statement
    : keyword=RETURN? value=expression
    ;

// Both conditional arms admit assignments. The nearest open '?' owns the ':'.
expression
    : left=conditional (eq=ASSIGN right=conditional)?
    ;

conditional
    : condition=binaryExpression ('?' yes=expression (':' no=expression)?)?
    ;

// ANTLR assigns precedence in alternative order.
binaryExpression
    : base=atom
    | left=binaryExpression op=ARROW right=binaryExpression
    | op=(SUB | '!') operand=binaryExpression
    | left=binaryExpression op=(MUL | DIV) right=binaryExpression
    | left=binaryExpression op=(ADD | SUB) right=binaryExpression
    | left=binaryExpression op=(LT | LTE | GT | GTE) right=binaryExpression
    | left=binaryExpression op=(EQ | NEQ) right=binaryExpression
    | left=binaryExpression op=AND right=binaryExpression
    | left=binaryExpression op=OR right=binaryExpression
    | left=binaryExpression op=NULL_COALESCE right=binaryExpression
    ;

arguments
    : values+=expression (',' values+=expression)*
    ;

atom
    : ( NUMBER unit=FLOAT_SUFFIX?
      | DOT fraction=NUMBER unit=FLOAT_SUFFIX?
      | STRING
      | TRUE
      | FALSE
      | ID
      | FLOAT_SUFFIX
      | BREAK
      | CONTINUE
      | '{' body=statements '}'
      | '(' inner=expression (separator=SEMI SEMI* tail=statements?)? ')'
      ) (parts+=suffix)*
    ;

// Numeric and empty segments can occur within contiguous resource aliases.
suffix
    : member=(MEMBER | RESERVED_MEMBER)
    | dot=DOT ( name=(ID | FLOAT_SUFFIX | BREAK | CONTINUE | RETURN | TRUE | FALSE)
              | number=NUMBER tail=(ID | FLOAT_SUFFIX | BREAK | CONTINUE | RETURN | TRUE | FALSE)?
              )?
    | '(' args=arguments? ')'
    | '[' index=expression ']'
    ;

// Keep ordinary field access in one token. A spaced dot still uses DOT.
RESERVED_MEMBER: '.' (BREAK | CONTINUE | RETURN | TRUE | FALSE);
MEMBER: '.' ID;
DOT: '.';
ARROW: '->';
AND: '&&';
OR: '||';
LT: '<';
LTE: '<=';
GT: '>';
GTE: '>=';
ADD: '+';
SUB: '-';
MUL: '*';
DIV: '/';
NULL_COALESCE: '??';
EQ: '==';
NEQ: '!=';
SEMI: ';';
ASSIGN: '=';
BREAK: 'break';
CONTINUE: 'continue';
RETURN: 'return';
TRUE: 'true';
FALSE: 'false';
// A standalone f is also a legal identifier, for example in f(x).
FLOAT_SUFFIX: 'f';
ID: [a-z_] [a-z_0-9]*;
NUMBER: [0-9]+ ('.' [0-9]*)? ('e' [+-]? [0-9]+)?;
STRING: '\'' ~[']* '\'';
WS: [ \t\r\n]+ -> skip;
// Never let lexer recovery silently delete an invalid character.
INVALID: .;
