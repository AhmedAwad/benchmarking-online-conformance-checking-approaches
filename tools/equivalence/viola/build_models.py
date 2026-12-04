"""
Upstream VIOLA model compilation for the equivalence scenarios.

For each scenario dir (proxy.txt = training log, events.tsv = stream):
  1. discover-dfg.py: drop duplicate (case, activity) rows keeping the first,
     then the directly-follows graph with start/end activities (as pm4py).
  2. build-egsm.py, verbatim except for the sensor rules: the original
     derives rules[activity] from a decision tree over sensor features; the
     benchmark stream carries activity labels, so every activity a gets its
     own boolean "sensor" f_<a> and rules[a] = isInfoModel(SensorData, f_<a>, 0.5, ">").
     The information model lists one feature per activity seen in the
     training log or the stream (unknown activities = sensors matching no rule).

Writes viola-siena.xml, viola-infoModel.xsd, viola-features.txt per scenario.
Run:  python build_models.py <equivalence dir>
"""
import os
import sys
import xml.etree.ElementTree as ET



def compile_scenario(d):
    traces = [l.strip().split(',') for l in open(os.path.join(d, 'proxy.txt'), encoding='utf-8') if l.strip()]
    # --- discover-dfg.py: drop_duplicates(['Case_ID','Label'], keep='first'),
    # then pm4py.discover_dfg on the event log. pm4py's native DFG variant is a
    # Counter over consecutive pairs in trace order (start/end activities
    # likewise), and the .dfg export/import round trip keeps edge order; it is
    # computed directly here (the local pm4py is 1.3.4, without discover_dfg).
    dfg, start_activities, end_activities = {}, {}, {}
    for tr in traces:
        dedup = list(dict.fromkeys(tr))
        if not dedup:
            continue
        start_activities[dedup[0]] = start_activities.get(dedup[0], 0) + 1
        end_activities[dedup[-1]] = end_activities.get(dedup[-1], 0) + 1
        for x, y in zip(dedup, dedup[1:]):
            dfg[(x, y)] = dfg.get((x, y), 0) + 1

    events = [l.rstrip('\n').split('\t')[1] for l in open(os.path.join(d, 'events.tsv'), encoding='utf-8') if l.strip()]
    acts = []
    for a in [x for tr in traces for x in tr] + events:
        a = a.replace(' ', '_')
        if a not in acts:
            acts.append(a)
    features = ['f_' + a for a in acts]
    rules = {a: 'GSM.isInfoModel("SensorData", "f_' + a + '", 0.5, ">")' for a in acts}

    # --- build-egsm.py (verbatim from here, prints and view_dfg removed) ---
    pres = dict()
    succs = dict()

    for kx, vx in dfg.items():
        pre = pres.get(kx[1].replace(' ', '_'))
        if not pre:
            pres[(kx[1].replace(' ', '_'))] = list()
        pres[(kx[1].replace(' ', '_'))].append(kx[0].replace(' ', '_'))
        succ = succs.get(kx[0].replace(' ', '_'))
        if not succ:
            succs[(kx[0].replace(' ', '_'))] = list()
        succs[(kx[0].replace(' ', '_'))].append(kx[1].replace(' ', '_'))

    for sa in start_activities:
        if (sa.replace(' ', '_') not in pres):
            pres[(sa.replace(' ', '_'))] = list()

    for ea in end_activities:
        if (ea.replace(' ', '_') not in succs):
            succs[(ea.replace(' ', '_'))] = list()

    infomodelxsd = ET.Element('xs:schema', {'xmlns:xs': 'http://www.w3.org/2001/XMLSchema', 'attributeFormDefault': 'unqualified', 'elementFormDefault': 'qualified'})
    elem = ET.SubElement(infomodelxsd, 'xs:element', {'name': 'SensorData'})
    ct = ET.SubElement(elem, 'xs:complexType')
    ET.SubElement(ct, 'xs:attribute', {'name': 'status', 'type': 'xs:string', 'use': 'required'})
    for feature in features:
        ET.SubElement(ct, 'xs:attribute', {'name': feature, 'type': 'xs:integer', 'use': 'required'})

    compositeapp = ET.Element('ca:CompositeApplicationType', {'xmlns:ca': 'http://siena.ibm.com/model/CompositeApplication', 'version': '2.0', 'name': 'Definitions_1_application'})
    eventmodel = ET.SubElement(compositeapp, 'ca:EventModel', {'id': 'Definitions_1_eventModel', 'name': 'Definitions_1_eventModel'})
    ET.SubElement(eventmodel, 'ca:Event', {'id': 'SensorData_e', 'name': 'SensorData_e'})
    ET.SubElement(eventmodel, 'ca:Event', {'id': 'SensorData_l', 'name': 'SensorData_l'})
    definitions = ET.SubElement(compositeapp, 'ca:Component', {'id': 'Definitions_1'})
    infomodel = ET.SubElement(definitions, 'ca:InformationModel', {'id': 'infoModel', 'rootDataItemId': 'infoModel'})
    ET.SubElement(infomodel, 'ca:DataItem', {'id': "infoModel", 'rootElement': 'infoModel', 'schemaUri': 'data/infoModel.xsd'})
    gsm = ET.SubElement(definitions, 'ca:GuardedStageModel', {'id': 'test_GSM', 'name': 'Default Process'})
    procstage = ET.SubElement(gsm, 'ca:Stage', {'id': 'process', 'name': 'Default Process'})

    for activity in pres:
        ET.SubElement(procstage, 'ca:DataFlowGuard', {'eventIds': 'SensorData_e', 'expression': '(' + rules[activity] + ') and GSM.isEventOccurring(SensorData_e)', 'id': 'process_' + activity + '_dfg', 'language': 'JEXL', 'name': 'Process ' + activity + ' data flow guard'})
        valstage = ET.SubElement(procstage, 'ca:SubStage', {'id': activity, 'name': activity})
        ET.SubElement(valstage, 'ca:DataFlowGuard', {'eventIds': 'SensorData_e', 'expression': '(' + rules[activity] + ') and GSM.isEventOccurring(SensorData_e)', 'id': activity + '_dfg', 'language': 'JEXL', 'name': activity + ' data flow guard'})
        if len(succs[activity]) == 0:
            vm = ET.SubElement(valstage, 'ca:Milestone', {'eventIds': '', 'id': activity + '_m', 'name': activity + ' milestone'})
            ET.SubElement(vm, 'ca:Condition', {'expression': 'GSM.isMilestoneAchieved(' + activity + '_run_m)', 'id': activity + '_m_c', 'language': 'JEXL', 'name': activity + ' milestone condition'})
            m = ET.SubElement(procstage, 'ca:Milestone', {'eventIds': '', 'id': 'process_' + activity + '_m', 'name': 'process ' + activity + ' milestone'})
            ET.SubElement(m, 'ca:Condition', {'expression': 'GSM.isMilestoneAchieved(' + activity + '_m)', 'id': 'process_' + activity + '_m_c', 'language': 'JEXL', 'name': 'Process ' + activity + ' milestone condition'})
        else:
            if len(succs[activity]) == 1 and succs[activity][0] == activity:
                vm = ET.SubElement(valstage, 'ca:Milestone', {'eventIds': succ + '_s', 'id': activity + '_m_' + succ, 'name': activity + ' milestone'})
                ET.SubElement(vm, 'ca:Condition', {'expression': 'false', 'id': activity + '_m_c', 'language': 'JEXL', 'name': activity + ' milestone condition'})
            else:
                vmcexpr = ''
                vm = ET.SubElement(valstage, 'ca:Milestone', {'eventIds': '', 'id': activity + '_m', 'name': activity + ' milestone'})
                for succ in succs[activity]:
                    if succ != activity:
                        vmcexpr = vmcexpr + 'GSM.isStageActive(' + succ + ')'
                        if (succ != succs[activity][-1]):
                            vmcexpr = vmcexpr + ' or '
                ET.SubElement(vm, 'ca:Condition', {'expression': 'GSM.isMilestoneAchieved(' + activity + '_run_m) and (' + vmcexpr + ')', 'id': activity + '_m_c', 'language': 'JEXL', 'name': activity + ' milestone condition'})
        vpfgexpr = ''
        firstactexp = '('
        for sa in start_activities:
            if sa.replace(' ', '_') == activity:
                firstactexp = firstactexp + 'not ('
                for a2 in pres:
                    firstactexp = firstactexp + 'GSM.isStageActive(' + a2 + ')'
                    if (a2 != list(pres)[-1]):
                        firstactexp = firstactexp + ' or '
                    else:
                        firstactexp = firstactexp + ')'
        predexp = '('
        for pre in pres[activity]:
            predexp = predexp + 'GSM.isStageActive(' + pre + ')'
            if (pre != pres[activity][-1]):
                predexp = predexp + ' or '
        if firstactexp != '(':
            if predexp != '(':
                vpfgexpr = firstactexp + ') or ' + predexp + ')'
            else:
                vpfgexpr = firstactexp + ')'
        else:
            vpfgexpr = predexp + ')'
        ET.SubElement(valstage, 'ca:ProcessFlowGuard', {'id': activity + '_pfg', 'name': activity + ' process flow guard', 'expression': vpfgexpr})
        actstage = ET.SubElement(valstage, 'ca:SubStage', {'id': activity + '_run', 'name': activity + ' running'})
        ET.SubElement(actstage, 'ca:DataFlowGuard', {'eventIds': 'SensorData_e', 'expression': '(' + rules[activity] + ') and GSM.isEventOccurring(SensorData_e)', 'id': activity + '_run_dfg', 'language': 'JEXL', 'name': activity + ' running data flow guard'})
        am = ET.SubElement(actstage, 'ca:Milestone', {'eventIds': 'SensorData_l', 'id': activity + '_run_m', 'name': activity + ' running milestone'})
        ET.SubElement(am, 'ca:Condition', {'expression': 'not (' + rules[activity] + ')' + ' and GSM.isEventOccurring(SensorData_l)', 'id': activity + '_run_m_c', 'language': 'JEXL', 'name': activity + ' running milestone condition'})

    ET.ElementTree(compositeapp).write(os.path.join(d, 'viola-siena.xml'), xml_declaration=True, encoding='utf-8')
    ET.ElementTree(infomodelxsd).write(os.path.join(d, 'viola-infoModel.xsd'), xml_declaration=True, encoding='utf-8')
    with open(os.path.join(d, 'viola-features.txt'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(features) + '\n')
    print(os.path.basename(d), 'stages:', list(pres))


if __name__ == '__main__':
    root = sys.argv[1]
    for name in sorted(os.listdir(root)):
        d = os.path.join(root, name)
        if os.path.isdir(d):
            compile_scenario(d)
