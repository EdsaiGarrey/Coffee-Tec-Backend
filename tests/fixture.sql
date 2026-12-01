CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO rol(nombre) VALUES ('administrador'), ('gerente'), ('empleado');
INSERT INTO empleado(nombre,puesto) VALUES ('Administración QA','Administrador'),('Gerencia QA','Gerente'),('Caja QA','Empleado'),('Caja 2 QA','Empleado');
INSERT INTO usuario(id_empleado,id_rol,nombre_usuario,correo,contrasena_hash,debe_cambiar_clave)
SELECT id_empleado,CASE id_empleado WHEN 1 THEN 1 WHEN 2 THEN 2 ELSE 3 END,
       'cuentaqa'||id_empleado, 'rol'||id_empleado||'@coffee.test',
       crypt('CoffeeTecSoloPruebas42',gen_salt('bf',5)),FALSE
FROM empleado ORDER BY id_empleado;
INSERT INTO categoria(nombre,tipo) VALUES ('Bebidas calientes','Bebidas'),('Panadería','Alimentos');
INSERT INTO producto(id_categoria,nombre,descripcion,precio,stock)
VALUES (1,'Cappuccino','Café y leche',48.50,100),(2,'Croissant','Pan de mantequilla',32.00,25),(1,'Último café','Control de existencias',29,1);
INSERT INTO insumo(nombre,unidad_medida,stock_actual,stock_minimo) VALUES ('Grano de café','g',2000,100),('Leche','ml',3000,100),('Harina','g',5000,100);
INSERT INTO detalle_insumo_producto VALUES (1,1,18),(1,2,130),(2,3,45),(3,1,12);
INSERT INTO cliente(nombre) VALUES ('Cliente QA');
INSERT INTO caja(nombre) VALUES ('Caja de mostrador'),('Caja auxiliar');
INSERT INTO pedido(folio,id_cliente,id_empleado,id_usuario,tipo_servicio,estado)
VALUES ('BASE-QA',1,3,3,'para_llevar','entregado');
INSERT INTO detalle_pedido(id_pedido,id_producto,cantidad,precio_unitario) VALUES (1,1,1,48.50);
INSERT INTO venta(id_pedido,id_usuario,estado,total) VALUES (1,3,'pagada',48.50);
INSERT INTO detalle_venta(id_venta,id_detalle_pedido,nombre_producto,cantidad,precio_unitario)
VALUES (1,1,'Cappuccino',1,48.50);
INSERT INTO pago(id_venta,monto_total,estado) VALUES (1,48.50,'completado');
INSERT INTO detalle_pago(id_pago,metodo,monto) VALUES (1,'efectivo',48.50);
