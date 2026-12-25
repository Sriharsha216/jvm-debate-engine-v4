# JVM Debate Engine V4

**Already completed results** kosam [research note](docs/research/JVM_V4_1_Research_Note.pdf) open cheyyi. Motham malli run cheyyalsina avasaram ledu.

## Phone nunchi

1. **JVM_Debate_V4_Colab.ipynb** file download chesuko. ZIP lo kuda **colab** folder lo undhi.
2. [Colab](https://colab.research.google.com/) open chesi **File → Upload notebook** lo aa file select cheyyi. Mobile lo menu kanipinchakapothe Chrome lo **Desktop site** on cheyyi.
3. **Connect** nokki **Runtime → Run all** select cheyyi. First cell lo default ga **DEMO = False** untundhi. Java, Ollama, rendu models runtime ki download avuthayi. First run lo approx 2.5 GB Colab runtime ki download avuthundhi. Quick test kosam DEMO on cheyyachu.
4. **Ask the agents** cell lo answer, independent reply, critic result choodachu. Kotha question kosam first cell lo QUESTION, ANSWER_TYPE marchi first cell, tarvata cell 4 malli run cheyyi.
5. Last cell results ZIP isthundhi. Private questions unte JSON public ga share cheyyadaniki mundu review cheyyi.

Colab runtime reset ayithe local files povachu. Optional ga **SAVE_TO_DRIVE** enable chesthe checkpoints nee Drive ki copy avuthayi. Model, runtime or plan marithe **EXPERIMENT** ki kotha name ivvu. Colab lo notebook controls untayi. Full dashboard Windows or Linux lo open cheyyachu.

Optional ga 20 claims repeat cheyyali ante **RUN_CLAIM_SUITE** on cheyyi. **RUN_BENCHMARK** vere six-trial demo. First time rendu off lo unchu.

## Windows laptop lo

- **Quick demo** kosam ZIP extract chesi Java 25 tho **start-demo.cmd** double-click cheyyi. Browser open avvakapothe http://127.0.0.1:8080/ open cheyyi. Demo replies scripted. **Heap claim → Run debate** nokku. Three TRUE votes vachina [1, 3, 2, 3] min-heap lo duplicate 3 vundhi kabatti answer withhold chestundhi.
- **Real models** kosam Ollama start chesi **prepare-models.cmd** run cheyyi. Downloads complete ayyaka **start-live.cmd** open cheyyi. Online API key avasaram ledu.
- 8 GB RAM ki mundu same Qwen model rendu dropdowns lo pettu. Oka slot saripothundhi. Tarvata review model ni SmolLM2 ki marchi try cheyyi.
- **Number** or **Choice letter** lo invalid format vasthe **Guided JSON** select cheyyi. General question aithe **Free text** select cheyyi.
- Server stop cheyyalante terminal lo **Ctrl+C** nokku. Demo and live okesari same port lo start cheyyaku.

## Output ardham chesukovadam

**MATCH** ante calculator or nuvvu ichina reference tho answer match ayyindhi. **UNCHECKED** ante external check ledu. **FALSE_CONSENSUS** ante CLAIM lo three roles same wrong vote icharu. Arithmetic lo first two solvers same wrong answer icharu. **ABSTAIN_CONFLICT** ante conflict resolve avvaledu kabatti final answer khaali ga undhi. Rendu models agree ayina answer thappu avvachu.


**CLAIM** lo VERIFIED ante majority ki source support vundhi. CONTRADICTED ante source tho conflict. UNVERIFIED ante ee limited list lo match ledu leda votes saripoledu. Free text lo unverified answer visible ga undachu. Source link open chesi verify cheyyi.

## GitHub

VS Code lo empty screen unna problem ledu. ZIP ni extract chesi **File → Open Folder → jvm-debate-engine-v4** select cheyyi. [GitHub steps](docs/GITHUB.md) follow avvu. Original V3 repository separate ga untundhi.
