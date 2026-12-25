/*
 * Copyright 2026 Viscosiety B.V.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.viscosiety.contrib.tester.mvc;

import java.beans.PropertyDescriptor;
import java.util.Arrays;
import org.springframework.beans.BeanUtils;
import org.springframework.core.ResolvableType;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.support.WebBindingInitializer;

public class ToBindingInitializer implements WebBindingInitializer {

	@Override
	public void initBinder(WebDataBinder theBinder) {
		theBinder.setFieldMarkerPrefix("__");
		allowOwnFieldsOnly(theBinder);
	}

	/**
	 * ViscoSuite change: a form takes its own fields and nothing else. The tester UI answers without a login, and
	 * data binding would otherwise follow any property path a caller sends, such as {@code encoding.bytes[5]}
	 * (CVE-2026-59282). A binder without a form behind it (a single request parameter) binds no fields.
	 */
	private static void allowOwnFieldsOnly(WebDataBinder theBinder) {
		Class<?> form = null;
		if (theBinder.getTarget() != null) {
			form = theBinder.getTarget().getClass();
		} else {
			// The form object is created after this call; its type is known already.
			ResolvableType type = theBinder.getTargetType();
			form = type == null ? null : type.resolve();
		}
		if (form == null) {
			return;
		}
		String[] fields = Arrays.stream(BeanUtils.getPropertyDescriptors(form))
				.filter(p -> p.getWriteMethod() != null)
				.map(PropertyDescriptor::getName)
				.toArray(String[]::new);
		// An empty list would mean "everything", so a form without fields gets a name that matches nothing.
		theBinder.setAllowedFields(fields.length == 0 ? new String[] {"-"} : fields);
	}
}
