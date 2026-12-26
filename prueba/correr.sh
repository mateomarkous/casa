python3 prueba/nube.py > nube.txt 2>&1 < /dev/null &
N=$!
sleep 2
python3 -u prueba/probar.py > salida.txt 2>&1
cat salida.txt
kill $N; tail -5 nube.txt; exit 0
