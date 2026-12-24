import ast
import json
import sys

VERSION = 'cpython/3.14.3;reverse-python/1'

def analyze(path, source):
    empty = {'status': 'PARSE_FAILED', 'symbols': [], 'issues': [], 'chunks': [], 'dependencies': [], 'version': VERSION}
    if not isinstance(source, str) or len(source.encode('utf-8')) > 2097152:
        return empty
    try:
        tree = ast.parse(source, filename='<source-data>', mode='exec')
        nodes = list(ast.walk(tree))
        if len(nodes) > 200000:
            return empty
        symbols, issues, dependencies = [], [], []
        lines = [bytearray(line.encode('utf-8')) for line in source.splitlines(keepends=True)]
        # AST only: never import, compile to executable code, eval or execute target content.
        for node in nodes:
            if isinstance(node, ast.Constant) and isinstance(node.value, (str, bytes)):
                for row in range(node.lineno-1, node.end_lineno):
                    start = node.col_offset if row == node.lineno-1 else 0
                    end = node.end_col_offset if row == node.end_lineno-1 else len(lines[row])
                    for col in range(start, end):
                        if lines[row][col] not in (10, 13):
                            lines[row][col] = 32
            if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)) and len(symbols) < 256:
                symbols.append({'name': node.name, 'kind': 'TYPE' if isinstance(node, ast.ClassDef) else 'CALLABLE', 'startLine': node.lineno, 'endLine': node.end_lineno})
            if isinstance(node, ast.Import):
                dependencies.extend(item.name for item in node.names)
            if isinstance(node, ast.ImportFrom):
                dependencies.append('.' * node.level + (node.module or ''))
            if isinstance(node, ast.BinOp) and isinstance(node.op, (ast.Div, ast.FloorDiv, ast.Mod)) and len(issues) < 256:
                def number(value):
                    if isinstance(value, ast.Constant) and type(value.value) in (int, float):
                        return value.value
                    if isinstance(value, ast.UnaryOp) and isinstance(value.op, (ast.UAdd, ast.USub)):
                        inner = number(value.operand)
                        return None if inner is None else -inner if isinstance(value.op, ast.USub) else inner
                    return None
                if number(node.left) is not None and number(node.right) == 0:
                    issues.append({'rule': 'PYTHON_LITERAL_ZERO_DIVISOR', 'startLine': node.lineno, 'endLine': node.end_lineno,
                                   'expected': 'Numeric divisor must be nonzero', 'actual': 'Numeric literal arithmetic has a zero divisor',
                                   'status': 'VERIFIED', 'verificationMethod': 'STATIC', 'oracleType': 'PYTHON_NUMERIC_ZERO_DIVISION'})
        # Tokenizer identifies comments without treating # inside strings as comments.
        import io
        import tokenize
        plain_lines = source.splitlines()
        for token in tokenize.generate_tokens(io.StringIO(source).readline):
            if token.type == tokenize.COMMENT:
                row = token.start[0]-1
                start = len(plain_lines[row][:token.start[1]].encode('utf-8'))
                for col in range(start, len(lines[row])):
                    if lines[row][col] not in (10, 13):
                        lines[row][col] = 32
        masked = [line.decode('utf-8') for line in lines]
        chunks, remaining = [], 131072
        for symbol in symbols:
            if remaining <= 0 or len(chunks) >= 256:
                break
            text = ''.join(masked[symbol['startLine']-1:symbol['endLine']])
            cap = min(16384, remaining)
            chunks.append({'symbol': symbol['name'], 'startLine': symbol['startLine'], 'endLine': symbol['endLine'], 'text': text[:cap], 'truncated': len(text) > cap})
            remaining -= min(len(text), cap)
        return {'status': 'PARSED', 'symbols': symbols, 'issues': issues, 'chunks': chunks, 'dependencies': sorted(set(dependencies))[:256], 'version': VERSION}
    except (SyntaxError, ValueError, RecursionError, MemoryError, UnicodeError, IndexError):
        return empty

if __name__ == '__main__':
    for line in sys.stdin:
        try:
            request = json.loads(line)
            result = analyze(request['path'], request['source'])
            print(json.dumps(result, ensure_ascii=True), flush=True)
        except Exception:
            print(json.dumps({'status': 'PARSE_FAILED', 'symbols': [], 'issues': [], 'chunks': [], 'dependencies': [], 'version': VERSION}), flush=True)
