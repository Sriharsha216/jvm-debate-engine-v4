"""Offline regression tests for the notebook's command output handling."""
import ast
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import uuid


class ColabJson(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[2]
        book = json.loads((root / 'colab/JVM_Debate_V4_Colab.ipynb').read_text(encoding='utf8'))
        code = [ast.parse(''.join(c['source'])) for c in book['cells'] if c['cell_type'] == 'code']
        helper = next(n for tree in code for n in tree.body
                      if isinstance(n, ast.FunctionDef) and n.name == 'java_json')
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.path = Path(tmp.name)
        scope = dict(BASE=[], ROOT=self.path, json=json, subprocess=subprocess, uuid=uuid)
        exec(compile(ast.Module(body=[helper],type_ignores=[]), '<notebook>', 'exec'), scope)
        self.read = scope['java_json']
        self.reply = json.dumps(dict(mode="DEMO", policy="VERIFIED", status="EVIDENCE_MATCH",
                                     elapsedMs=5, answer='FINAL: 27', consensus="SUPPORTED_AGREEMENT",
                                     evidenceStatus="MATCH", calls=[]))

    def test_timestamp_prefix(self):
        noisy = "[0.001s][warning][os,container] test\n"+self.reply+"\n"
        with self.assertRaises(json.JSONDecodeError) as error:
            json.loads(noisy)
        self.assertEqual(error.exception.pos, 6)
        with patch.object(subprocess,'run',return_value=subprocess.CompletedProcess([],0,noisy,'')):
            self.assertEqual(self.read('ask')['answer'], 'FINAL: 27')

    def test_metrics(self):
        obj = dict(totalEvents=5, inferenceCalls=3, policyDecisions=2)
        noisy = 'logging\n'+json.dumps(obj)+'\ntrailer'
        with patch.object(subprocess,'run',return_value=subprocess.CompletedProcess([],0,noisy,'')):
            self.assertEqual(self.read('metrics'),obj)

    def test_fail_closed(self):
        for text,code in [('',0), ('{invalid',0), (self.reply,1),
                          (self.reply+'\n'+self.reply,0), ('{}',0)]:
            with patch.object(subprocess,'run',return_value=subprocess.CompletedProcess([],code,text,'err')):
                with self.assertRaisesRegex(RuntimeError, 'diagnostics'):
                    self.read('ask')
        self.assertEqual(len(list((self.path/'diagnostics').glob('*.log'))), 5)


if __name__ == '__main__':
    unittest.main()
